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

    @Autowired CommunitySocial social;

    @Test
    void communityInboxSharesReadStateAndHidesReversedActions() {
        notifications.createNotification(author,"system","系统","保留","system",1L,null);
        community.react(reader,post,"like",true);
        community.react(reader,post,"like",true);
        community.react(reader,post,"save",true);
        social.follow(reader,author,true);
        social.follow(reader,author,true);
        assertThat(notifications.unreadInteractions(author)).isEqualTo(2);
        assertThat(notifications.interactions(author,1,"likes").get("total")).isEqualTo(1);
        assertThat(notifications.interactions(author,1,"follows").get("list").toString())
            .contains("/community?profile="+social.profile(reader,reader).id(),"Reader");
        community.react(reader,post,"like",false);
        assertThat(notifications.unreadInteractions(author)).isOne();
        social.follow(reader,author,false);
        assertThat(notifications.unreadInteractions(author)).isZero();
        community.react(reader,post,"like",true);
        notifications.readInteractions(author);
        assertThat(notifications.unreadInteractions(author)).isZero();
        assertThat(notifications.unreadCount(author)).isOne();
        assertThat(notifications.interactions(author,1,"all").get("total")).isEqualTo(1);
        assertThat(notifications.interactions(author,1,"unread").get("total")).isEqualTo(0);
        community.react(author,post,"like",true);
        assertThat(notifications.unreadInteractions(author)).isZero();
    }

    @Test
    void removedCommentsAndBlockedActorsDoNotLeaveUnreadMessages() {
        community.comment(reader,post,"第一条");
        long id=community.comments(author,post,1).items().get(0).id();
        community.comment(reader,post,"第二条");
        assertThat(notifications.interactions(author,1,"comments").get("total")).isEqualTo(2);
        community.removeComment(reader,post,id);
        assertThat(notifications.unreadInteractions(author)).isOne();
        community.react(reader,post,"like",true);
        social.follow(reader,author,true);
        safety.block(author,post,community.comments(author,post,1).items().get(0).id());
        assertThat(notifications.unreadCount(author)).isZero();
    }

    @Test
    void profileOnlySharesAggregateAchievementsOnOptIn() {
        community.react(reader,post,"save",true);
        community.react(reader,post,"like",true);
        challenges.change(author,7,"join");
        challenges.check(author,7,new CommunityChallenges.Check(challenges.board(author).today(),"私人感想",false),false);
        var own=social.profile(author,author);
        assertThat(own.milestones()).hasSize(1);
        assertThat(own.likes()).isOne();
        assertThat(own.saves()).isOne();
        assertThat(social.profile(reader,author).milestones()).isEmpty();
        social.bio(author,"一起进步",true);
        var shared=social.profile(reader,author);
        assertThat(shared.milestones().get(0).days()).isOne();
        assertThat(shared.toString()).contains("行动第一步").doesNotContain("私人感想");
        social.bio(author,"重新隐藏",false);
        assertThat(social.profile(reader,author).milestones()).isEmpty();
        community.withdraw(author,post);
        assertThat(social.profile(author,author).likes()).isZero();
        assertThat(social.profile(author,author).saves()).isZero();
    }

    @Test
    void followTopicsAndRecommendationsRespectBlocks() {
        social.bio(author,"每天进步一点");
        social.follow(reader,author,true);
        social.follow(reader,author,true);
        assertThat(social.profile(reader,author).followers()).isOne();
        assertThat(social.people(reader,false)).hasSize(1);
        assertThat(social.people(author,true)).hasSize(1);
        assertThatThrownBy(()->social.follow(reader,reader,true)).isInstanceOf(BusinessException.class);
        community.edit(author,post,new CommunityService.Edit("复习","阅读","学习备考",1,null,"计划",List.of("每天进步","阅读"),null));
        community.react(reader,post,"like",true);
        for(String view:List.of("following","recommended","hot")) {
            var item=community.discover(reader,view,"","",1,"阅读","计划",social.profile(reader,author).id()).items().get(0);
            assertThat(item.following()).isTrue();
            assertThat(item.topics()).contains("阅读");
        }
        assertThat(community.feed(reader,"latest","","#每天进步",1).items()).hasSize(1);
        assertThat(social.topics(reader)).hasSize(2);
        social.follow(reader,author,false);
        assertThat(community.feed(reader,"following","","",1).items()).isEmpty();
        social.follow(reader,author,true);
        safety.block(reader,post,null);
        assertThat(social.topics(reader)).isEmpty();
        assertThat(social.people(reader,false)).isEmpty();
        assertThatThrownBy(()->social.profile(reader,author)).isInstanceOf(BusinessException.class);
        assertThat(community.feed(reader,"recommended","","",1).items()).isEmpty();
    }

    @Test
    void galleryRequiresApprovalAndIsReplacedAsAUnit() {
        long id=community.publish(author,new Draft("今日","照片","其他",List.of(),null,"打卡",List.of("早起"),List.of(png,png)));
        assertThat(community.detail(reader,id).imageCount()).isZero();
        assertThat(community.detail(author,id).imageCount()).isEqualTo(2);
        assertThatThrownBy(()->community.photo(reader,id,1)).isInstanceOf(BusinessException.class);
        safety.reviewImage(id,1,true,null);
        assertThat(community.detail(reader,id).imageCount()).isEqualTo(2);
        assertThat(community.photo(reader,id,1)).isNotEmpty();
        assertThatThrownBy(()->community.photo(reader,id,2)).isInstanceOf(BusinessException.class);
        community.edit(author,id,new CommunityService.Edit("今日","删除","其他",2,null,null,List.of(),List.of()));
        assertThatThrownBy(()->community.photo(reader,id,0)).isInstanceOf(BusinessException.class);
        assertThat(social.topics(reader)).isEmpty();
    }

    @Test
    void schedulePickerOnlyReturnsOwnersIndependentItems() {
        var start=Timestamp.from(day.atTime(2,15).toInstant(java.time.ZoneOffset.UTC));
        for(long owner:List.of(reader,author)) jdbc.update("insert into schedule(user_id,title,time_type,start_time) values(?,?,?,?)",
            owner,"私密"+owner,"point_event",start);
        var rows=plans.candidates(reader,day.minusDays(1),day);
        assertThat(rows).containsExactly(new CommunityPlanService.Candidate("私密"+reader,2,"10:15",30,3));
        assertThatThrownBy(()->plans.candidates(reader,day,day.plusDays(7))).isInstanceOf(BusinessException.class);
    }

    @Test
    void answersAndPinsBelongToPostOwner() {
        long question=community.publish(author,new Draft("如何复习","请教","其他",List.of(),null,"问答",null,null));
        community.comment(reader,question,"分组复习");
        long answer=community.comments(author,question,1).items().get(0).id();
        assertThatThrownBy(()->community.answer(reader,question,answer)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->community.answer(author,post,answer)).isInstanceOf(BusinessException.class);
        community.answer(author,question,answer);
        community.comment(author,question,"谢谢");
        assertThat(community.comments(reader,question,1).items().get(0).id()).isEqualTo(answer);
        assertThat(community.detail(reader,question).acceptedComment()).isEqualTo(answer);
        assertThatThrownBy(()->community.pin(reader,post,true)).isInstanceOf(BusinessException.class);
        community.pin(author,post,true);
        assertThat(community.authorPosts(reader,question,1).items().get(0).id()).isEqualTo(post);
        community.pin(author,question,true);
        assertThat(community.detail(reader,post).pinned()).isFalse();
        community.removeComment(reader,question,answer);
        assertThat(community.detail(reader,question).acceptedComment()).isNull();
    }

    @Test
    void samplePlansImportAndUndoWithoutCreatingPosts() {
        var samples=plans.examples();
        assertThat(samples).hasSize(20);
        assertThat(samples.stream().mapToInt(s->s.items().size()).sum()).isEqualTo(63);
        long id=samples.get(0).id();
        assertThat(plans.preview(reader,id,request)).containsKey("scores");
        assertThat(plans.apply(reader,id,request)).hasSize(2);
        assertThat(plans.history(reader).get(0).exampleTitle()).isEqualTo(samples.get(0).title());
        assertThatThrownBy(()->plans.apply(reader,id,request)).isInstanceOf(BusinessException.class);
        assertThat(plans.undo(reader,id,day)).isEqualTo(2);
        assertThat(community.feed(reader,"latest","","",1).items()).hasSize(1);
        assertThatThrownBy(()->plans.preview(reader,-999,request)).isInstanceOf(BusinessException.class);
        jdbc.update("update community_setting set enabled=false");
        assertThatThrownBy(()->plans.examples()).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->plans.apply(reader,id,request)).isInstanceOf(BusinessException.class);
    }

    @Autowired CommunityChallenges challenges;
    @Autowired com.dayliane.schedule.ScheduleService schedules;

    @Test
    void checkinsArePrivateElasticAndIdempotent() {
        var board=challenges.board(reader);
        var today=board.today();
        var log=new CommunityChallenges.Check(today,"自己的笔记",false);
        assertThatThrownBy(()->challenges.check(reader,1,log,false)).isInstanceOf(BusinessException.class);
        challenges.change(reader,1,"join");
        challenges.change(reader,1,"join");
        assertThat(jdbc.queryForObject("select count(*) from schedule where user_id=?",Integer.class,reader)).isZero();
        challenges.check(reader,1,log,false);
        challenges.check(reader,1,log,false);
        assertThat(challenges.board(reader).challenges().get(0).entries()).hasSize(1);
        var other=challenges.board(author).challenges().get(0);
        assertThat(other.participants()).isOne();
        assertThat(other.entries()).isEmpty();
        assertThat(community.feed(reader,"mine","","",1).items()).isEmpty();
        challenges.change(reader,1,"pause");
        assertThatThrownBy(()->challenges.check(reader,1,log,true)).isInstanceOf(BusinessException.class);
        challenges.change(reader,1,"resume");
        challenges.check(reader,1,log,true);
        challenges.change(reader,1,"leave");
        assertThat(challenges.board(reader).challenges().get(0).participants()).isZero();
        jdbc.update("update community_setting set enabled=false");
        assertThatThrownBy(()->challenges.change(reader,1,"join")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->challenges.board(reader)).isInstanceOf(BusinessException.class);
    }

    @Test
    void checkinDatesAndGoalRespectLocalDay() {
        var today=challenges.board(reader).today();
        challenges.change(reader,3,"join");
        var yesterday=new CommunityChallenges.Check(today.minusDays(1),"补记",false);
        assertThatThrownBy(()->challenges.check(reader,3,yesterday,false)).isInstanceOf(BusinessException.class);
        jdbc.update("update community_challenge_member set joined_on=? where user_id=?",today.minusDays(7),reader);
        jdbc.update("insert into community_checkin(user_id,challenge_id,local_day,source) values(?,3,?,'manual')",reader,today.minusDays(6));
        for(int offset:List.of(1,-2))
            assertThatThrownBy(()->challenges.check(reader,3,new CommunityChallenges.Check(today.plusDays(offset),"",false),false))
                .isInstanceOf(BusinessException.class);
        challenges.check(reader,3,yesterday,false);
        challenges.check(reader,3,new CommunityChallenges.Check(today,"",false),false);
        assertThat(challenges.board(reader).challenges().get(2).entries()).hasSize(3);
        assertThatThrownBy(()->challenges.change(reader,3,"pause")).isInstanceOf(BusinessException.class);
        challenges.check(reader,3,yesterday,true);
        assertThat(challenges.board(reader).challenges().get(2).entries()).hasSize(2);
    }

    @Test
    void challengePlansNeedConsentAndCompletionAndSupportUndo() {
        var today=challenges.board(reader).today();
        var draft=new Request(today,List.of(new Selection(0,"15:30",2)));
        long key=challenges.board(reader).challenges().get(0).planId();
        assertThatThrownBy(()->plans.apply(reader,key,draft)).isInstanceOf(BusinessException.class);
        challenges.change(reader,1,"join");
        plans.preview(reader,key,draft);
        plans.apply(reader,key,draft);
        assertThat(plans.undo(reader,key,today)).isOne();
        assertThat(challenges.board(reader).challenges().get(0).scheduled()).isEmpty();
        long id=plans.apply(reader,key,draft).get(0);
        assertThatThrownBy(()->plans.apply(reader,key,draft)).isInstanceOf(BusinessException.class);
        var sync=new CommunityChallenges.Check(today,"",true);
        assertThatThrownBy(()->challenges.check(reader,1,sync,false)).isInstanceOf(BusinessException.class);
        schedules.setScheduleStatus(id,reader,"completed");
        assertThat(challenges.board(reader).challenges().get(0).entries()).isEmpty();
        challenges.check(reader,1,sync,false);
        assertThat(challenges.board(reader).challenges().get(0).entries().get(0).source()).isEqualTo("schedule");
        assertThatThrownBy(()->plans.undo(reader,key,today)).isInstanceOf(BusinessException.class);
    }

    @Autowired CommunityFolders folders;
    @Autowired CommunityMessages messages;

    @Test
    void foldersArePrivateAndDeletingOnlyUncategorizesVisibleSaves() throws Exception {
        community.react(reader,post,"save",true);
        long id=folders.save(reader,null,"备考");
        assertThat(folders.list(reader).get(0).count()).isOne();
        assertThatThrownBy(()->folders.save(reader,null,"备考")).isInstanceOf(BusinessException.class);
        community.react(author,post,"save",true);
        assertThatThrownBy(()->folders.move(author,post,id)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->folders.remove(author,id)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->folders.save(author,id,"篡改")).isInstanceOf(BusinessException.class);
        folders.move(reader,post,id);
        folders.save(reader,id,"阅读");
        assertThat(folders.list(reader).get(1)).isEqualTo(new CommunityFolders.Folder(id,"阅读",1));
        assertThat(community.detail(author,post).folderId()).isNull();
        assertThat(community.discover(reader,"saved","","",1,"","",null,0L).items()).isEmpty();
        mvc.perform(get("/api/v1/community/posts?view=saved&folder="+id).header("Authorization","Bearer "+auth.issueAccessToken(reader)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].folderId").value(id));
        folders.remove(reader,id);
        assertThat(community.discover(reader,"saved","","",1,"","",null,0L).items()).hasSize(1);
        community.react(reader,post,"save",false);
        assertThatThrownBy(()->folders.move(reader,post,0)).isInstanceOf(BusinessException.class);
    }

    @Test
    void hiddenPostsAreNotCountedInFolders() {
        community.react(reader,post,"save",true);
        long id=folders.save(reader,null,"资料");
        folders.move(reader,post,id);
        community.withdraw(author,post);
        assertThat(folders.list(reader).get(1).count()).isZero();
        assertThat(community.feed(reader,"saved","","",1).items()).isEmpty();
    }

    @Test
    void messageRecipientsCanReplyAndOnlyParticipantsCanRead() throws Exception {
        long profile=social.profile(author,author).id();
        String url="/api/v1/community/messages/"+profile;
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(post(url).header("Authorization","Bearer "+auth.issueAccessToken(reader))
            .contentType("application/json").content("{\"text\":\"第一条私信\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.mine").value(true));
        var contact=messages.contacts(author).get(0);
        assertThat(contact.name()).isEqualTo("Reader");
        assertThat(contact.unread()).isTrue();
        var first=messages.history(author,contact.profileId(),null,null).items().get(0);
        assertThat(first.mine()).isFalse();
        assertThat(first.text()).isEqualTo("第一条私信");
        var second=messages.send(reader,profile,"第二条私信");
        assertThat(notifications.unreadCount(author)).isOne();
        assertThat(notifications.unreadInteractions(author)).isZero();
        notifications.readInteractions(author);
        assertThat(notifications.listNotifications(author,1,20,null).toString())
            .contains("/community?dm="+contact.profileId()).doesNotContain("第一条私信","第二条私信");
        messages.read(author,contact.profileId(),first.id());
        assertThat(notifications.unreadMessages(author)).isOne();
        messages.read(author,contact.profileId(),second.id());
        assertThat(notifications.unreadMessages(author)).isZero();
        messages.send(author,contact.profileId(),"可以一起复习");
        assertThat(messages.contacts(reader).get(0).preview()).isEqualTo("可以一起复习");
        assertThat(messages.history(reader,profile,null,first.id()).items()).hasSize(2);
        assertThat(messages.history(reader,profile,second.id(),null).items()).hasSize(1);
        long third=auth.register("15110999073","Abc12345","Other","Asia/Shanghai");
        assertThat(messages.contacts(third)).isEmpty();
        assertThat(messages.history(third,profile,null,null).items()).isEmpty();
        assertThatThrownBy(()->messages.history(third,contact.profileId(),null,null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->messages.send(reader,contact.profileId(),"自己")).isInstanceOf(BusinessException.class);
    }

    @Test
    void earlierMessagesHaveNoOverlapAndStayInTheirOwnThread() {
        long profile=social.profile(author,author).id();
        messages.send(reader,profile,"最早");
        for(int i=1;i<=45;i++) {
            jdbc.update("insert into community_message(sender_id,recipient_id,content) values (?,?,?)",
                i%2==0?author:reader,i%2==0?reader:author,"消息"+i);
        }
        var recent=messages.history(reader,profile,null,null);
        assertThat(recent.more()).isTrue();
        assertThat(recent.items()).hasSize(40);
        assertThat(recent.items().get(0).text()).isEqualTo("消息6");
        var previous=messages.history(reader,profile,recent.items().get(0).id(),null);
        assertThat(previous.more()).isFalse();
        assertThat(previous.items()).extracting(CommunityMessages.Message::text)
            .containsExactly("最早","消息1","消息2","消息3","消息4","消息5");
        assertThat(messages.contacts(reader)).hasSize(1);
    }

    @Test
    void messageBlockingIsBilateralAndRespectsCommunitySwitch() {
        long profile=social.profile(author,author).id();
        assertThatThrownBy(()->messages.send(reader,profile,"  ")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->messages.send(reader,profile,"字".repeat(1001))).isInstanceOf(BusinessException.class);
        messages.send(reader,profile,"你好");
        long other=messages.contacts(author).get(0).profileId();
        messages.block(author,other);
        assertThat(messages.contacts(reader)).isEmpty();
        assertThat(messages.contacts(author)).isEmpty();
        assertThat(notifications.unreadCount(author)).isZero();
        assertThatThrownBy(()->messages.send(reader,profile,"再次发送")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->messages.history(author,other,null,null)).isInstanceOf(BusinessException.class);
        safety.unblock(author,reader);
        assertThat(messages.contacts(author)).hasSize(1);
        jdbc.update("update community_setting set enabled=false");
        assertThatThrownBy(()->messages.contacts(author)).isInstanceOf(BusinessException.class);
        assertThat(notifications.unreadMessages(author)).isZero();
    }

    @Autowired CommunityRecruitment recruitment;
    @Autowired com.dayliane.team.TeamService teamService;

    private long recruit(long team) {
        recruitment.publish(author,new CommunityRecruitment.Draft(team,"一起做毕设","每周一次进度交流",1));
        return recruitment.board(author,"manage",1,"毕设").items().get(0).id();
    }

    @Test
    void recruitmentOnlyAdmitsAfterManagerApprovalAndClosesAtCapacity() throws Exception {
        var team=teamService.createTeam(author,"设计小组");
        long teamId=(long)team.get("id");
        long id=recruit(teamId);
        long another=auth.register("15110999073","Abc12345","Other","Asia/Shanghai");
        var listing=recruitment.board(reader,"discover",1,"设计").items().get(0);
        assertThat(listing.teamId()).isNull();
        assertThat(listing.applications()).isEmpty();
        var base="/api/v1/community/recruitments";
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).header("Authorization","Bearer "+auth.issueAccessToken(reader)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].title").value("一起做毕设"))
            .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(team.get("inviteCode").toString()))));
        mvc.perform(post(base+"/"+id+"/applications").header("Authorization","Bearer "+auth.issueAccessToken(reader))
            .contentType("application/json").content("{\"message\":\"擅长交互设计\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
        recruitment.apply(another,id,"想参与开发");
        assertThat(teamService.activeMembers(teamId)).hasSize(1);
        assertThat(recruitment.board(another,"discover",1,"").toString()).doesNotContain("擅长交互设计");
        assertThat(notifications.unreadInteractions(author)).isEqualTo(2);
        var apps=recruitment.board(author,"manage",1,"").items().get(0).applications();
        long requestId=apps.stream().filter(a->a.nickname().equals("Reader")).findFirst().orElseThrow().id();
        mvc.perform(put(base+"/"+id+"/applications/"+requestId+"?decision=approve")
            .header("Authorization","Bearer "+auth.issueAccessToken(author)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
        assertThat(teamService.teamDetail(teamId,reader).get("role")).isEqualTo("member");
        assertThat(recruitment.board(another,"mine",1,"").items().get(0).state()).isEqualTo("closed");
        assertThat(recruitment.board(reader,"mine",1,"").items().get(0).teamId()).isEqualTo(teamId);
        assertThat(recruitment.board(author,"discover",1,"").items()).isEmpty();
        assertThat(notifications.unreadInteractions(author)).isZero();
        assertThat(notifications.interactions(reader,1,"recruit").get("list").toString()).contains("申请已通过");
        assertThatThrownBy(()->recruitment.review(author,id,requestId,"approve")).isInstanceOf(BusinessException.class);
        assertThat(teamService.activeMembers(teamId)).hasSize(2);
    }

    @Test
    void recruitmentRespectsRolesAndWithdrawalAndRejection() {
        long team=(long)teamService.createTeam(author,"测试团队").get("id");
        long id=recruit(team);
        assertThatThrownBy(()->recruit(team)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->recruitment.apply(author,id,"本人")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->recruitment.close(reader,id)).isInstanceOf(BusinessException.class);
        recruitment.apply(reader,id,"第一次");
        assertThatThrownBy(()->recruitment.apply(reader,id,"重复")).isInstanceOf(BusinessException.class);
        long application=recruitment.board(author,"manage",1,"").items().get(0).applications().get(0).id();
        assertThatThrownBy(()->recruitment.review(reader,id,application,"approve")).isInstanceOf(BusinessException.class);
        recruitment.withdraw(reader,id);
        assertThat(notifications.unreadInteractions(author)).isZero();
        assertThat(recruitment.board(author,"manage",1,"").items().get(0).applications()).isEmpty();
        recruitment.apply(reader,id,"第二次");
        assertThat(notifications.unreadInteractions(author)).isOne();
        assertThatThrownBy(()->recruitment.review(author,id,application,"approve")).isInstanceOf(BusinessException.class);
        long resubmitted=recruitment.board(author,"manage",1,"").items().get(0).applications().get(0).id();
        recruitment.review(author,id,resubmitted,"reject");
        assertThat(recruitment.board(reader,"mine",1,"").items().get(0).state()).isEqualTo("rejected");
        assertThat(teamService.activeMembers(team)).hasSize(1);
        recruitment.close(author,id);
        assertThat(recruit(team)).isNotEqualTo(id);
    }

    @Test
    void inviteWhilePendingDoesNotConsumeRecruitmentSlot() {
        var team=teamService.createTeam(author,"测试团队");
        long id=recruit((long)team.get("id"));
        recruitment.apply(reader,id,"申请");
        teamService.joinTeam(reader,team.get("inviteCode").toString());
        var item=recruitment.board(reader,"mine",1,"").items().get(0);
        assertThat(item.state()).isEqualTo("invited");
        assertThat(item.admitted()).isZero();
        assertThat(notifications.unreadInteractions(author)).isZero();
        assertThatThrownBy(()->recruitment.close(reader,id)).isInstanceOf(BusinessException.class);
        teamService.changeRole((long)team.get("id"),reader,author,"admin");
        recruitment.close(reader,id);
    }

    @Test
    void recruitmentsRespectTeamSwitchAndRejectLeakingTeamCode() throws Exception {
        var team=teamService.createTeam(author,"设计团队");
        long teamId=(long)team.get("id");
        var draft=new CommunityRecruitment.Draft(teamId,"加入我们","邀请码 "+team.get("inviteCode"),2);
        assertThatThrownBy(()->recruitment.publish(author,draft)).isInstanceOf(BusinessException.class);
        mvc.perform(post("/api/v1/community/recruitments").header("Authorization","Bearer "+auth.issueAccessToken(author))
            .contentType("application/json").content("""
                {"teamId":%d,"title":"设计搭档","description":"一起完成毕业设计","capacity":2}
                """.formatted(teamId))).andExpect(status().isOk()).andExpect(jsonPath("$.data").value(true));
        var open=recruitment.board(reader,"discover",1,"设计搭档").items().get(0);
        recruitment.apply(reader,open.id(),"我想参加");
        jdbc.update("update team_setting set enabled=false where id=1");
        assertThatThrownBy(()->recruitment.board(reader,"discover",1,"")).isInstanceOf(BusinessException.class);
        assertThat(notifications.unreadInteractions(author)).isZero();
        jdbc.update("update team_setting set enabled=true where id=1");
        assertThat(notifications.interactions(author,1,"recruit").get("list").toString()).contains("/community?recruit=manage");
        recruitment.close(author,open.id());
        assertThat(notifications.interactions(reader,1,"recruit").get("list").toString()).contains("/community?recruit=mine");
    }

    @Test
    void blockedUsersCannotApplyOrBeApproved() {
        long id=recruit((long)teamService.createTeam(author,"测试团队").get("id"));
        recruitment.apply(reader,id,"申请");
        long application=recruitment.board(author,"manage",1,"").items().get(0).applications().get(0).id();
        safety.block(reader,post,null);
        assertThat(recruitment.board(reader,"discover",1,"").items()).isEmpty();
        assertThat(notifications.unreadInteractions(author)).isZero();
        assertThatThrownBy(()->recruitment.review(author,id,application,"approve")).isInstanceOf(BusinessException.class);
        jdbc.update("update community_setting set enabled=false");
        assertThatThrownBy(()->recruitment.board(reader,"mine",1,"")).isInstanceOf(BusinessException.class);
    }

    @Test
    void oneDayChallengeIsUsableThroughAuthenticatedApi() throws Exception {
        var base="/api/v1/community/challenges";
        var token="Bearer "+auth.issueAccessToken(reader);
        var today=challenges.board(reader).today();
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(put(base+"/7/membership?action=join").header("Authorization",token))
            .andExpect(status().isOk());
        mvc.perform(put(base+"/7/checkins").header("Authorization",token).contentType("application/json")
                .content(community.encode(Map.of("day",today.toString(),"note","迈出第一步"))))
            .andExpect(status().isOk());
        mvc.perform(get(base).header("Authorization",token)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.challenges[6].entries[0].day").value(today.toString()))
            .andExpect(jsonPath("$.data.challenges[6].challenge.goal").value(1))
            .andExpect(jsonPath("$.data.challenges[6].planId").value(-10007));
        mvc.perform(delete(base+"/7/checkins?day="+today).header("Authorization",token))
            .andExpect(status().isOk());
        assertThat(challenges.board(reader).challenges().get(6).entries()).isEmpty();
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
