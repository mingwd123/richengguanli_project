package com.dayliane.community;

import com.dayliane.auth.AuthService;
import com.dayliane.common.BusinessException;
import com.dayliane.community.CommunityPlanService.Request;
import com.dayliane.community.CommunityPlanService.Selection;
import com.dayliane.community.CommunityService.Draft;
import com.dayliane.community.CommunityService.Item;
import com.dayliane.fatigue.FatigueService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CommunityTests {
    @Autowired MockMvc mvc;
    @Autowired AuthService auth;
    @Autowired CommunitySafety safety;
    @Autowired CommunityAppeals appeals;
    @Autowired com.dayliane.notification.NotificationService notifications;
    @Autowired JdbcTemplate jdbc;
    @Autowired CommunityService community;
    @Autowired CommunityPlanService plans;
    @Autowired FatigueService fatigue;
    long author, reader, post;
    final LocalDate day = LocalDate.of(2027, 3, 10);
    final Request request = new Request(day, List.of(new Selection(0, "08:00", 3), new Selection(1, "09:15", 4)));

    @BeforeEach
    void setup() {
        author = auth.register("15110999071", "Abc12345", "Author", "Asia/Shanghai");
        reader = auth.register("15110999072", "Abc12345", "Reader", "Asia/Shanghai");
        assertThat(community.enabled()).isFalse();
        jdbc.update("update community_setting set enabled=true");
        post = community.publish(author, new Draft("复习", "午后阅读", "学习备考", List.of(
                new Item("背词", 1, "10:00", 30, 2), new Item("阅读", 1, "11:00", 30, 2))));
    }

    @Test
    void importRechecksAllConflictsAndRequiresExplicitConfirmation() {
        var second = community.publish(author, new Draft("冲突", "另一批", "其他",
                List.of(new Item("冲突事项", 1, "08:00", 30, 2))));
        var original = new Request(day, List.of(new Selection(0, "08:00", 2)));
        assertThat(plans.preview(reader, second, original).get("conflictVersion")).isEqualTo("");
        var ids = plans.apply(reader, post, request);
        assertThatThrownBy(() -> plans.apply(reader, second, original)).hasMessageContaining("重新预览");
        String version = (String)plans.preview(reader, second, original).get("conflictVersion");
        var accepted = new Request(day, original.selected(), version);
        jdbc.update("update schedule set title='临时会议' where id=?", ids.get(0));
        assertThatThrownBy(() -> plans.apply(reader, second, accepted)).hasMessageContaining("重新预览");
        var latest = (String)plans.preview(reader, second, original).get("conflictVersion");
        assertThat(plans.apply(reader, second, new Request(day, original.selected(), latest))).hasSize(1);
    }

    @Test
    void dstGapAndRepeatedHourRejectImport() {
        jdbc.update("update `user` set timezone='America/New_York' where id=?", reader);
        for (var test : List.of(new Request(LocalDate.of(2027,3,14), List.of(new Selection(0,"02:15",2))),
                new Request(LocalDate.of(2027,11,7), List.of(new Selection(0,"01:15",2))))) {
            assertThatThrownBy(() -> plans.apply(reader, post, test)).hasMessageContaining("夏令时");
        }
        assertThat(count()).isZero();
    }

    @Test
    void appealsArePrivateAndReviewIsAudited() throws Exception {
        String path = "/api/v1/community/appeals";
        String owner = "Bearer " + auth.issueAccessToken(author);
        String other = "Bearer " + auth.issueAccessToken(reader);
        jdbc.update("insert into admin_user(username,password_hash,role,status) values(?,?,'admin','active')",
                "appealmod", new BCryptPasswordEncoder().encode("Abc12345"));
        String admin = "Bearer " + auth.adminLogin("appealmod", "Abc12345", "127.0.0.1").get("accessToken");
        safety.report(reader, post, null, "举报私密信息");
        safety.resolve(safety.reports(true,1).items().get(0).id(), "hidden");
        long id = appeals.list(author, 1).items().get(0).id();
        mvc.perform(get(path).header("Authorization", other)).andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(get(path).header("Authorization", owner)).andExpect(jsonPath("$.data.items[0].reason").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].subject").doesNotExist());
        assertThatThrownBy(() -> appeals.submit(reader, id, "他人")).isInstanceOf(BusinessException.class);
        mvc.perform(post(path + "/" + id).header("Authorization", owner).contentType("application/json")
                .content("{\"reason\":\"请核实\"}")).andExpect(status().isOk());
        assertThatThrownBy(() -> appeals.submit(author, id, "再次")).isInstanceOf(BusinessException.class);
        mvc.perform(put("/api/v1/admin/community/appeals/" + id).header("Authorization", admin)
                .contentType("application/json").content("{\"approve\":true,\"reply\":\"已恢复\"}"))
                .andExpect(status().isOk());
        assertThat(community.detail(reader, post).title()).isEqualTo("复习");
        assertThat(appeals.list(author,1).items().get(0).reply()).isEqualTo("已恢复");
        assertThat(appeals.list(null,1,true).items().get(0).state()).isEqualTo("approved");
        assertThat(jdbc.queryForObject("select count(*) from admin_operation_log where target_type='community_case'",Integer.class)).isOne();
        assertThatThrownBy(() -> appeals.review(id,false,"再次")).isInstanceOf(BusinessException.class);
    }

    @Test
    void withdrawalClosesPendingAppealWithoutRestoringContent() {
        safety.report(reader, post, null, "待复核");
        safety.resolve(safety.reports(true,1).items().get(0).id(), "hidden");
        long id = appeals.list(author,1).items().get(0).id();
        appeals.submit(author,id,"请核实");
        community.withdraw(author,post);
        assertThat(appeals.list(null,1).items()).isEmpty();
        assertThat(appeals.list(author,1).items().get(0).state()).isEqualTo("closed");
        assertThatThrownBy(() -> appeals.review(id,true,"恢复")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> community.detail(reader,post)).isInstanceOf(BusinessException.class);
    }

    @Test
    void muteAndCommentReviewsAreSeparateAndExpiredCasesAreClosed() {
        community.comment(reader, post, "讨论");
        safety.report(author, post, community.comments(author,post,1).items().get(0).id(), "广告");
        long report = safety.reports(true,1).items().get(0).id();
        safety.resolve(report, "hidden");
        safety.resolve(report, "mute");
        var cases = appeals.list(reader,1).items();
        for (var item : cases) appeals.submit(reader,item.id(),"请复核");
        assertThat(appeals.list(null,1).items()).hasSize(2);
        appeals.review(cases.get(1).id(), true, "恢复评论");
        assertThat(community.comments(author,post,1).items()).hasSize(1);
        assertThatThrownBy(() -> community.comment(reader,post,"测试")).isInstanceOf(BusinessException.class);
        appeals.review(cases.get(0).id(), false, "维持禁言");
        assertThat(appeals.list(reader,1).items().get(0).state()).isEqualTo("rejected");
        safety.resolve(report, "unmute");
        safety.resolve(report, "mute");
        long latest = appeals.list(reader,1).items().get(0).id();
        appeals.submit(reader,latest,"请重审");
        jdbc.update("update community_case set until_at='2020-01-01' where id=?", latest);
        assertThat(appeals.list(null,1).items()).isEmpty();
        assertThatThrownBy(() -> appeals.review(latest,true,"过期")).isInstanceOf(BusinessException.class);
    }

    @Test
    void interactionsAndVisibility() {
        community.react(reader, post, "save", true);
        community.react(reader, post, "like", true);
        community.react(reader, post, "like", true);
        community.comment(reader, post, "有用");
        var item = community.feed(reader, "saved", "学习备考", "阅读", 1).items().get(0);
        assertThat(item.likes()).isOne();
        assertThat(item.mine()).isFalse();
        assertThat(item.comments()).isOne();
        assertThat(community.comments(author, post, 1).items().get(0).mine()).isFalse();
        assertThat(community.feed(author, "saved", "", "", 1).items()).isEmpty();
        assertThatThrownBy(() -> community.withdraw(reader, post)).isInstanceOf(BusinessException.class);
        jdbc.update("update community_post set state='hidden' where id=?", post);
        assertThat(community.feed(reader, "latest", "", "", 1).items()).isEmpty();
        assertThatThrownBy(() -> community.comments(reader, post, 1)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> plans.apply(reader, post, request)).isInstanceOf(BusinessException.class);
    }

    @Test
    void previewMatchesImportedLoadAndCopiesSurviveWithdrawal() {
        var preview = plans.preview(reader, post, request);
        var scores = (List<?>) preview.get("scores");
        assertThat(scores).hasSize(1);
        assertThat(count()).isZero();
        var ids = plans.apply(reader, post, request);
        assertThat(ids).hasSize(2);
        assertThat(jdbc.queryForObject("select start_time from schedule where id=?", Timestamp.class, ids.get(0))
                .toInstant().toString()).isEqualTo("2027-03-10T00:00:00Z");
        assertThat(((Map<?,?>) scores.get(0)).get("after")).isEqualTo(fatigue.daily(reader, day).get("predictedScore"));
        assertThatThrownBy(() -> plans.apply(reader, post, request)).isInstanceOf(BusinessException.class);
        community.withdraw(author, post);
        assertThatThrownBy(() -> plans.preview(reader, post, request)).isInstanceOf(BusinessException.class);
        assertThat(count()).isEqualTo(2);
    }

    @Test
    void disabledAndInvalidSelectionsCannotWrite() {
        assertThatThrownBy(() -> plans.apply(reader, post, new Request(day, List.of(
                new Selection(0, "12:00", 2), new Selection(0, "13:00", 2))))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> plans.preview(reader, post, new Request(day, List.of(
                new Selection(1, "23:50", 2))))).isInstanceOf(BusinessException.class);
        jdbc.update("update community_setting set enabled=false");
        assertThatThrownBy(() -> community.feed(reader, "latest", "", "", 1)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> plans.apply(reader, post, request)).isInstanceOf(BusinessException.class);
        assertThat(count()).isZero();
    }

    @Test
    void disabledTrackingStillAllowsImport() {
        fatigue.daily(reader, day);
        jdbc.update("update user_fatigue_profile set fatigue_tracking_enabled=false where user_id=?", reader);
        assertThat(plans.preview(reader, post, request).get("scores")).isEqualTo(List.of());
        assertThat(plans.apply(reader, post, request)).hasSize(2);
    }

    @Test
    void authenticatedRoutesAndModerationAreEnforcedAndAudited() throws Exception {
        String base = "/api/v1/community/posts";
        String admin = "/api/v1/admin/community";
        String userToken = "Bearer " + auth.issueAccessToken(reader);
        String password = new BCryptPasswordEncoder().encode("Abc12345");
        jdbc.update("insert into admin_user(username,password_hash,role,status) values(?,?,'admin','active')", "communitymod", password);
        String adminToken = "Bearer " + auth.adminLogin("communitymod", "Abc12345", "127.0.0.1").get("accessToken");
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).header("Authorization", userToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].author").value("Author"))
                .andExpect(jsonPath("$.data.items[0].phone").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].authorId").doesNotExist());
        mvc.perform(post(base + "/" + post + "/preview").header("Authorization", userToken)
                        .contentType("application/json").content("""
                        {"start":"2027-03-10","selected":[{"index":1,"level":4,"time":"08:00"}]}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.dates[0]").value("2027-03-10"));
        mvc.perform(put(admin + "/settings?enabled=false").header("Authorization", adminToken))
                .andExpect(status().isForbidden());
        mvc.perform(put(admin + "/posts/" + post + "/hidden?hidden=true").header("Authorization", adminToken))
                .andExpect(status().isOk());
        mvc.perform(get(base).header("Authorization", userToken)).andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(get(admin).header("Authorization", adminToken)).andExpect(jsonPath("$.data.posts.items[0].state").value("hidden"));
        jdbc.update("update admin_user set role='super_admin' where username='communitymod'");
        mvc.perform(put(admin + "/settings?enabled=false").header("Authorization", adminToken))
                .andExpect(status().isOk());
        mvc.perform(get(base).header("Authorization", userToken)).andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("select count(*) from admin_operation_log where target_type in ('community_post','community_setting')",
                Integer.class)).isEqualTo(2);
    }

    @Test
    void closingCommunityHidesOldNotificationsAndPreservesPersonalCopies() {
        community.comment(reader,post,"评论");
        plans.apply(reader,post,request);
        assertThat(notifications.unreadCount(author)).isOne();
        jdbc.update("update community_setting set enabled=false");
        assertThat(notifications.unreadCount(author)).isZero();
        assertThat(notifications.listNotifications(author,1,10,null).get("total")).isEqualTo(0);
        assertThatThrownBy(() -> community.detail(author,post)).isInstanceOf(BusinessException.class);
        assertThat(count()).isEqualTo(2);
        jdbc.update("update community_setting set enabled=true");
        assertThat(notifications.unreadCount(author)).isOne();
    }

    @Test
    void communityRateLimitsRemainPerActionAndPerUserUnderConcurrency() {
        var limiter = new com.dayliane.ticket.TicketRateLimiter();
        long accepted = java.util.stream.IntStream.range(0,60).parallel().filter(i -> {
            try {
                limiter.checkAndRecord(reader,"community_report",5,30);
                return true;
            } catch (BusinessException denied) {
                assertThat(denied.getCode()).isEqualTo(429);
                return false;
            }
        }).count();
        assertThat(accepted).isEqualTo(5);
        limiter.checkAndRecord(author,"community_report",5,30);
        limiter.checkAndRecord(reader,"community_comment",15,300);
    }

    @Test
    void repliesRespectPostOwnershipAndVisibility() {
        community.comment(reader, post, "第一个问题");
        long root = community.comments(author, post, 1).items().get(0).id();
        community.comment(author, post, "回答", root);
        var reply = community.comments(reader, post, 1).items().get(0);
        assertThat(reply.replyAuthor()).isEqualTo("Reader");
        assertThat(notifications.unreadCount(reader)).isOne();
        assertThat(notifications.listNotifications(reader, 1, 10, null).get("total")).isEqualTo(1);
        long another = community.publish(author, new Draft("另一个帖子", "内容", "其他", List.of()));
        assertThatThrownBy(() -> community.comment(reader, another, "回复", root)).isInstanceOf(BusinessException.class);
        safety.block(reader, post, null);
        assertThat(community.feed(reader, "latest", "", "", 1).items()).isEmpty();
        assertThat(notifications.unreadCount(reader)).isZero();
        assertThatThrownBy(() -> plans.preview(reader, post, request)).isInstanceOf(BusinessException.class);
        assertThat(community.comments(author, post, 1).items().get(0).replyAuthor()).isNull();
        safety.unblock(reader, author);
        assertThat(community.detail(reader, post).comments()).isEqualTo(2);
    }

    @Test
    void reportsPreserveEvidenceAndMuteOnlyCommunityWriting() {
        community.comment(reader, post, "原始内容");
        long comment = community.comments(author, post, 1).items().get(0).id();
        safety.report(author, post, comment, "广告");
        var report = safety.reports(true, 1).items().get(0);
        assertThat(report.evidence()).isEqualTo("原始内容");
        safety.resolve(report.id(), "hidden");
        assertThat(community.comments(author, post, 1).items()).isEmpty();
        safety.resolve(report.id(), "mute");
        assertThatThrownBy(() -> community.comment(reader, post, "测试")).isInstanceOf(BusinessException.class);
        assertThat(community.detail(reader, post).comments()).isZero();
        safety.resolve(report.id(), "unmute");
        community.comment(reader, post, "已解除");
        assertThat(community.detail(author, post).comments()).isOne();
    }

    static final String png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";

    @Test
    void imageAndTextEditsCannotReplacePlanOrOverwriteNewerVersion() {
        var edit = new CommunityService.Edit("改标题", "改正文", "工作效率", 1, png);
        assertThatThrownBy(() -> community.edit(reader, post, edit)).isInstanceOf(BusinessException.class);
        community.edit(author, post, edit);
        assertThat(community.detail(reader, post).items()).hasSize(2);
        assertThat(community.detail(reader, post).hasImage()).isFalse();
        assertThat(community.detail(author, post).imageState()).isEqualTo("pending");
        assertThat(community.pendingImages("",1).items()).hasSize(1);
        assertThatThrownBy(() -> community.image(reader,post)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> safety.reviewImage(post,1,true,null)).isInstanceOf(BusinessException.class);
        safety.reviewImage(post,2,true,null);
        assertThat(community.pendingImages("",1).items()).isEmpty();
        assertThat(community.image(reader, post)).startsWith((byte) 0xff, (byte) 0xd8);
        assertThatThrownBy(() -> community.edit(author, post, edit)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CommunityImage.encode("YWJj")).isInstanceOf(BusinessException.class);
        community.withdraw(author, post);
        assertThatThrownBy(() -> community.image(reader, post)).isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectedPicturesAndReviewerNotesArePrivate() {
        community.edit(author,post,new CommunityService.Edit("标题","正文","其他",1,png));
        assertThatThrownBy(() -> safety.reviewImage(post,2,false," ")).isInstanceOf(BusinessException.class);
        safety.reviewImage(post,2,false,"请遮盖隐私");
        assertThat(community.image(author,post)).isNotEmpty();
        assertThat(community.detail(author,post).imageNote()).isEqualTo("请遮盖隐私");
        assertThat(community.detail(reader,post).imageNote()).isNull();
        assertThat(community.detail(reader,post).imageState()).isNull();
        assertThatThrownBy(() -> community.image(reader,post)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> safety.report(reader,post,null,"过期",2)).isInstanceOf(BusinessException.class);
        safety.report(reader,post,null,"文字举报",3);
        assertThat(safety.reports(true,1).items().get(0).capturedImage()).isFalse();
        community.edit(author,post,new CommunityService.Edit("标题","正文","其他",3,png));
        assertThat(community.detail(author,post).imageState()).isEqualTo("pending");
        assertThat(community.detail(author,post).imageNote()).isNull();
    }

    @Test
    void evidenceRequiresAdminAndSurvivesImageRemovalAndWithdrawal() throws Exception {
        community.edit(author,post,new CommunityService.Edit("标题","正文","其他",1,png));
        jdbc.update("insert into admin_user(username,password_hash,role,status) values(?,?,'admin','active')",
                "imgmod", new BCryptPasswordEncoder().encode("Abc12345"));
        String admin = "Bearer " + auth.adminLogin("imgmod","Abc12345","127.0.0.1").get("accessToken");
        String other = "Bearer " + auth.issueAccessToken(reader);
        String path = "/api/v1/admin/community/posts/" + post + "/image";
        String body = "{\"revision\":2,\"approve\":true}";
        mvc.perform(put(path).header("Authorization",other).contentType("application/json").content(body))
                .andExpect(status().is4xxClientError());
        mvc.perform(put(path).header("Authorization",admin).contentType("application/json").content(body))
                .andExpect(status().isOk());
        var image = community.image(reader,post);
        community.comment(reader,post,"评论");
        safety.report(author,post,community.comments(author,post,1).items().get(0).id(),"举报评论");
        assertThat(safety.reports(true,1).items().get(0).capturedImage()).isFalse();
        safety.report(reader,post,null,"配图有误",3);
        var report = safety.reports(true,1).items().get(0);
        assertThat(report.imageAvailable()).isTrue();
        community.edit(author,post,new CommunityService.Edit("修改","移除配图","其他",3,""));
        assertThat(safety.reports(true,1).items().get(0).previousVersion()).isTrue();
        assertThatThrownBy(() -> safety.resolve(report.id(),"hidden")).hasMessageContaining("版本已变化");
        safety.resolve(report.id(),"confirmed");
        assertThat(community.detail(reader,post).title()).isEqualTo("修改");
        community.withdraw(author,post);
        safety.purgeExpiredEvidence();
        String evidence = "/api/v1/admin/community/reports/" + report.id() + "/image";
        mvc.perform(get(evidence).header("Authorization",other)).andExpect(status().is4xxClientError());
        mvc.perform(get(evidence).header("Authorization",admin)).andExpect(status().isOk())
                .andExpect(content().bytes(image)).andExpect(header().string("Cache-Control","private, no-store"));
        assertThat(jdbc.queryForObject("select count(*) from admin_operation_log where target_type='community_report'",Integer.class)).isOne();
    }

    @Test
    void evidenceIsSharedButExpiresSeparatelyForEachReport() {
        long third = auth.register("15110999073", "Abc12345", "Third", "Asia/Shanghai");
        community.edit(author,post,new CommunityService.Edit("标题","正文","其他",1,png));
        safety.reviewImage(post,2,true,null);
        safety.report(reader,post,null,"举报1");
        safety.report(third,post,null,"举报2");
        var reports = safety.reports(true,1).items();
        long first = reports.get(1).id(), second = reports.get(0).id();
        assertThat(jdbc.queryForObject("select count(*) from community_report_image", Integer.class)).isOne();
        safety.resolve(first,"dismissed");
        assertThat(safety.reports(false,1).items().get(0).imageExpiresAt()).isNotBlank();
        jdbc.update("update community_report set image_expires_at='2020-01-01' where id=?",first);
        assertThatThrownBy(() -> safety.evidence(first)).isInstanceOf(BusinessException.class);
        safety.purgeExpiredEvidence();
        assertThat(safety.evidence(second)).isNotEmpty();
        safety.resolve(second,"hidden");
        jdbc.update("update community_report set image_expires_at='2020-01-01' where id=?",second);
        safety.purgeExpiredEvidence();
        assertThat(jdbc.queryForObject("select count(*) from community_report_image", Integer.class)).isZero();
        assertThat(community.adminImage(post)).isNotEmpty();
    }

    @Test
    void conflictPreviewAndUndoAreScopedToOneUnchangedBatch() {
        var overlap = new Request(day, List.of(new Selection(0, "08:00", 3), new Selection(1, "08:15", 4)));
        assertThat((List<?>)plans.preview(reader, post, overlap).get("conflicts")).hasSize(1);
        plans.apply(reader, post, request);
        var history = plans.history(reader);
        assertThat(history.get(0).count()).isEqualTo(2);
        assertThatThrownBy(() -> plans.undo(author, post, day)).isInstanceOf(BusinessException.class);
        assertThat(plans.undo(reader, post, day)).isEqualTo(2);
        assertThat(plans.history(reader)).isEmpty();
        var ids = plans.apply(reader, post, request);
        jdbc.update("update schedule set title='已改名' where id=?", ids.get(1));
        assertThatThrownBy(() -> plans.undo(reader, post, day)).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("select count(*) from schedule where user_id=? and deleted_at is null", Integer.class, reader)).isEqualTo(2);
    }

    @Test
    void publicProfileUsesVisiblePostAndEditsRequireReselection() {
        community.publish(reader, new Draft("他人帖子", "正文", "其他", List.of()));
        assertThat(community.authorPosts(reader, post, 1).items()).extracting(CommunityService.Post::id).containsExactly(post);
        jdbc.update("update community_post set featured=true where id=?", post);
        assertThat(community.feed(reader, "featured", "", "", 1).items()).hasSize(1);
        community.edit(author, post, new CommunityService.Edit("更新", "新正文", "其他", 1, null));
        assertThat(community.feed(reader, "featured", "", "", 1).items()).isEmpty();
        safety.block(reader, post, null);
        assertThatThrownBy(() -> community.authorPosts(reader, post, 1)).isInstanceOf(BusinessException.class);
    }

    int count() {
        return jdbc.queryForObject("select count(*) from schedule where user_id=?", Integer.class, reader);
    }
}
