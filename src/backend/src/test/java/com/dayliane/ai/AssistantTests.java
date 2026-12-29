package com.dayliane.ai;

import com.dayliane.auth.AuthService;
import com.dayliane.common.BusinessException;
import com.dayliane.schedule.ScheduleService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static com.dayliane.ai.AssistantPlanner.*;
import static com.dayliane.ai.AssistantService.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AssistantTests {
    @Autowired com.dayliane.fatigue.FatigueService fatigue;
    @Autowired AssistantService assistant;
    @Autowired AiService ai;
    @Autowired CompanionController companion;

    @Test void companionIsPrivateAndGrantsOneVisitPerDay() throws Exception {
        long user=auth.register("15109099808","Abc12345","A","Asia/Shanghai");
        String token="Bearer "+auth.issueAccessToken(user);
        long other=auth.register("15109099809","Abc12345","B","UTC");
        var look=new CompanionController.Look("团团","mist","bow");
        assertThat(companion.update(token,look).data().name()).isEqualTo("团团");
        assertThat(companion.pet(token).data().days()).isEqualTo(1);
        assertThat(companion.pet(token).data().days()).isEqualTo(1);
        assertThat(companion.get("Bearer "+auth.issueAccessToken(other)).data().days()).isZero();
        var crown=new CompanionController.Look("团团","mist","crown");
        assertThatThrownBy(()->companion.update(token,crown)).isInstanceOf(BusinessException.class);
        db.update("update cat_companion set visits=6,last_visit=? where user_id=?",day.minusDays(1),user);
        assertThat(companion.pet(token).data().days()).isEqualTo(7);
        assertThat(companion.update(token,crown).data().accessory()).isEqualTo("crown");
        add(user,"私人标题",day.atTime(16,0).atZone(zone).toInstant());
        configureProvider();
        when(transport.send(any(),anyString(),anyString(),any())).thenReturn(reply(Map.of("suggestion","一起歇一会儿吧")));
        assertThat(companion.message(token).data()).containsEntry("message","一起歇一会儿吧");
        verify(transport).send(any(),argThat(body->body.contains("pendingToday")&&!body.contains("私人标题")&&!body.contains("团团")),anyString(),any());
    }
    @Test void companionUnlocksUseDaysAndRoundsUseTheAccountDay() {
        long uid=auth.register("15109099779","Abc12345","A","Asia/Shanghai");
        String token="Bearer "+auth.issueAccessToken(uid);
        long midnight=day.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        companion.round(token,new CompanionController.Round("focus",midnight-1,25));
        companion.round(token,new CompanionController.Round("rest",midnight,5));
        var before=day.minusDays(2);
        var after=day.minusDays(1);
        assertThat(companion.diary(token,YearMonth.from(before).toString()).data().get(before).focus).isEqualTo(25);
        assertThat(companion.diary(token,YearMonth.from(after).toString()).data().get(after).rests).isEqualTo(1);
        assertThat(companion.pet(token).data().xp()).isEqualTo(7);
        var flower=new CompanionController.Look("小白","snow","flower");
        db.update("update cat_companion set visits=2 where user_id=?",uid);
        assertThatThrownBy(()->companion.update(token,flower)).isInstanceOf(BusinessException.class);
        db.update("update cat_companion set visits=3 where user_id=?",uid);
        assertThat(companion.update(token,flower).data().xp()).isEqualTo(17);
        var forest=new CompanionController.Look("小白","snow","flower","gentle","forest");
        db.update("update cat_companion set visits=29 where user_id=?",uid);
        assertThatThrownBy(()->companion.update(token,forest)).isInstanceOf(BusinessException.class);
        db.update("update cat_companion set visits=30 where user_id=?",uid);
        assertThat(companion.update(token,forest).data().room()).isEqualTo("forest");
    }

    @Test void diaryIsScopedAndDeduplicatesCompletedTimers() {
        long uid=auth.register("15109099777","Abc12345","A","Asia/Shanghai");
        String token="Bearer "+auth.issueAccessToken(uid);
        String other="Bearer "+auth.issueAccessToken(auth.register("15109099778","Abc12345","B","UTC"));
        var look=new CompanionController.Look("大橘","ginger","none","lively","classic");
        assertThat(companion.update(token,look).data().personality()).isEqualTo("lively");
        assertThatThrownBy(()->companion.update(token,new CompanionController.Look("大橘","ginger","none","lively","forest")))
                .isInstanceOf(BusinessException.class);
        long end=old.toEpochMilli();
        var round=new CompanionController.Round("focus",end,25);
        companion.round(token,round);
        companion.round(token,round);
        companion.round(token,new CompanionController.Round("rest",end+300000,5));
        assertThatThrownBy(()->companion.round(token,new CompanionController.Round("rest",end,200))).isInstanceOf(BusinessException.class);
        String month=YearMonth.from(day.minusDays(1)).toString();
        var p=companion.diary(token,month).data().get(day.minusDays(1));
        assertThat(p.focus).isEqualTo(25);
        assertThat(p.rests).isEqualTo(1);
        assertThat(companion.diary(other,month).data()).isEmpty();
        assertThat(companion.pet(token).data().xp()).isEqualTo(7);
        assertThat(companion.diary(token,YearMonth.from(day).toString()).data().get(day).visited).isTrue();
        for (var gift:Map.of("medal",100,"halo",365).entrySet()) {
            var updated=new CompanionController.Look("大橘","ginger",gift.getKey(),"lively","forest");
            db.update("update cat_companion set visits=? where user_id=?",gift.getValue()-1,uid);
            assertThatThrownBy(()->companion.update(token,updated)).isInstanceOf(BusinessException.class);
            db.update("update cat_companion set visits=? where user_id=?",gift.getValue(),uid);
            assertThat(companion.update(token,updated).data().accessory()).isEqualTo(gift.getKey());
        }
    }
    @Autowired AuthService auth;
    @Autowired ScheduleService schedules;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockBean AiHttpTransport transport;
    final ZoneId zone=ZoneId.of("Asia/Shanghai");
    final LocalDate day=LocalDate.now(zone);
    final Instant old=day.minusDays(1).atTime(12,0).atZone(zone).toInstant();

    long add(long uid,String title,Instant time){
        return ((Number)schedules.createSchedule(uid,Map.of("title",title,"timeType","duration_task",
                "startTime",time.toString(),"endTime",time.plusSeconds(3600).toString())).get("id")).longValue();
    }
    Instant start(long id) {
        return db.queryForObject("select start_time from schedule where id=?",java.sql.Timestamp.class,id).toInstant();
    }
    Query overdue(){return new Query("overdue","balanced",null,null,null);}

    @Test void recoveryChangesNextPlanButNotOriginalRatingOrCalendar(){
        long uid=auth.register("15109099829","Abc12345","Dynamic","Asia/Shanghai");
        long task=add(uid,"整理",old);
        fatigue.submitSurvey(uid,Map.of("score",73));
        assertThat(assistant.preview(uid,overdue(),true)).containsEntry("gentle",true)
                .containsEntry("dynamicScore",73).containsEntry("score",73);
        long walk=((Number)schedules.createSchedule(uid,Map.of("title","休息","startTime",Instant.now().toString(),
                "timeType","point_event","recoveryType","walk_stretch","expectedMinutes",30)).get("id")).longValue();
        schedules.setScheduleStatus(walk,uid,"completed");
        assertThat(assistant.preview(uid,overdue(),true)).containsEntry("gentle",false)
                .containsEntry("dynamicScore",66).containsEntry("score",73).containsEntry("predicted",0);
        assertThat(start(task)).isEqualTo(old);
        verifyNoInteractions(transport);
    }

    @Test void previewIsReadOnlyPartialSelectionIsScopedAndReversible(){
        long uid=auth.register("15109099801","Abc12345","P","Asia/Shanghai");
        long id=add(uid,"整理",old), other=add(uid,"文档",old.plusSeconds(5000));
        add(uid,"会议",old);
        var preview=assistant.preview(uid,overdue(),true);
        assertThat((List<?>)preview.get("moves")).hasSize(2);
        assertThat((List<?>)preview.get("kept")).hasSize(1);
        assertThat(start(id)).isEqualTo(old);
        var selection=new Selection((String)preview.get("token"),Set.of(id));
        long second=auth.register("15109099804","Abc12345","Z","Asia/Shanghai");
        assertThatThrownBy(()->assistant.commit(second,selection,false)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->assistant.commit(uid,new Selection(selection.token(),Set.of(-1L)),false)).isInstanceOf(BusinessException.class);
        assistant.commit(uid,selection,false);
        assertThat(start(id)).isAfter(Instant.now());
        assertThat(start(other)).isEqualTo(old.plusSeconds(5000));
        var undo=new Selection((String)assistant.lastUndo(uid).get("token"),null);
        assistant.commit(uid,undo,true);
        assertThat(start(id)).isEqualTo(old);
        assertThat(assistant.lastUndo(uid)).isEmpty();
        assertThatThrownBy(()->assistant.commit(uid,selection,false)).isInstanceOf(BusinessException.class);
    }
    @Test void stalePreviewCannotOverwriteAnotherDevice(){
        long uid=auth.register("15109099802","Abc12345","P","Asia/Shanghai");
        long id=add(uid,"整理",old);
        var preview=assistant.preview(uid,overdue(),true);
        add(uid,"临时会议",Instant.now().plusSeconds(1200));
        assertThatThrownBy(()->assistant.commit(uid,new Selection((String)preview.get("token"),Set.of(id)),false))
                .isInstanceOf(BusinessException.class);
        assertThat(start(id)).isEqualTo(old);
        assertThat(assistant.review(uid,"week",false)).containsKey("facts");
        db.update("update `user` set ai_record_enabled=false where id=?",uid);
        assertThatThrownBy(()->assistant.preview(uid,overdue(),true)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(transport);
    }
    @Test void intentUsesExistingProviderAndMovesReminderWithoutSendingScheduleData() throws Exception {
        long uid=auth.register("15109099803","Abc12345","P","Asia/Shanghai");
        Instant tomorrow=day.plusDays(1).atTime(10,0).atZone(zone).toInstant();
        long id=add(uid,"学习私密标题",tomorrow);
        schedules.updateSchedule(id,uid,Map.of("remindAt",tomorrow.minusSeconds(600).toString()));
        db.update("delete from ai_config");
        db.update("insert into ai_config (provider,model_name,api_base_url,enabled) values (?,?,?,true)","test","test-model","https://8.8.8.8/v1");
        String date=day.plusDays(1).toString();
        var intent=Map.of("action","move","from",date,"to",date,"keyword","学习","maxUrgency",5,"target",date,"at","19:00");
        when(transport.send(any(),anyString(),anyString(),any(Duration.class))).thenReturn(reply(intent),reply(Map.of("suggestion","保持节奏")));
        var preview=assistant.preview(uid,new Query("chat","balanced","把明天的学习调整到晚上七点",null,null));
        assistant.commit(uid,new Selection((String)preview.get("token"),Set.of(id)),false);
        assertThat(start(id)).isEqualTo(tomorrow.plusSeconds(32400));
        assertThat(db.queryForObject("select remind_at from reminder where target_id=? and status='pending' and user_id=?",java.sql.Timestamp.class,id,uid).toInstant()).isEqualTo(start(id).minusSeconds(600));
        add(uid,"今日",day.atTime(14,0).atZone(zone).toInstant());
        assertThat(assistant.review(uid,"day",true)).containsEntry("summary","保持节奏");
        verify(transport,times(2)).send(any(),argThat(body->!body.contains("私密标题")),anyString(),any());
    }
    private void configureProvider() {
        db.update("delete from ai_api_key");
        db.update("delete from ai_config");
        db.update("insert into ai_config (provider,model_name,api_base_url,enabled) values (?,?,?,true)",
                "test","planner-model","https://8.8.8.8/v1");
    }

    @Test void modelOrderingDeterminesActualSlotsAndInvalidReferencesNeverProduceDrafts() throws Exception {
        long uid=auth.register("15109099805","Abc12345","P","Asia/Shanghai");
        long a=add(uid,"保密日程甲",old);
        long b=add(uid,"保密日程乙",old.plusSeconds(5400));
        configureProvider();
        when(transport.send(any(),anyString(),anyString(),any())).thenReturn(
                reply(Map.of("suggestion","先处理第二项","order",List.of(2,1),"defer",List.of())),
                reply(Map.of("suggestion","改为第一项","order",List.of(1,2))),
                reply(Map.of("suggestion","不合法","order",List.of(1,1))),
                reply(Map.of("suggestion","不合法","order",List.of(1,9000))));
        var first = assistant.preview(uid,overdue());
        var second = assistant.preview(uid,overdue());
        assertThat(first).containsEntry("source","ai").containsEntry("model","planner-model").containsKey("token");
        assertThat(((Map<?,?>)((List<?>)first.get("moves")).get(0)).get("id")).isEqualTo(b);
        assertThat(((Map<?,?>)((List<?>)second.get("moves")).get(0)).get("id")).isEqualTo(a);
        for (int i=0;i<2;i++) assertThat(assistant.preview(uid,overdue())).containsEntry("source","error").doesNotContainKey("token");
        verify(transport,times(4)).send(any(),argThat(body->!body.contains("保密日程")),anyString(),any());
        assertThat(db.queryForObject("select count(*) from ai_usage_log where user_id=? and feature_type='assistant_overdue' and status='failed'",Integer.class,uid)).isEqualTo(2);
        assertThat(start(a)).isEqualTo(old);
    }

    @Test void twoWeekAnalysisSkipsEmptyCalendarsAndShowsProviderFailure() throws Exception {
        long uid=auth.register("15109099806","Abc12345","P","Asia/Shanghai");
        configureProvider();
        assertThat(ai.analyzeFortnight(uid,true)).containsEntry("source","empty");
        assertThat(assistant.preview(uid,new Query("today","balanced",null,null,null))).containsEntry("source","empty");
        verifyNoInteractions(transport);
        var first=day.plusDays(1);
        add(uid,"不发送的标题",first.atTime(15,0).atZone(zone).toInstant());
        when(transport.send(any(),anyString(),anyString(),any())).thenReturn(
                reply(Map.of("suggestion","明天留出一小时","focusDate",first.toString())),
                new AiHttpTransport.Response(401,"rejected"));
        var ok=ai.analyzeFortnight(uid,true);
        assertThat(ok).containsEntry("pendingCount",1).containsEntry("summary","明天留出一小时")
                .containsEntry("model","planner-model").containsEntry("focusDate",first.toString());
        assertThat((List<?>)ok.get("days")).hasSize(14);
        assertThat(ai.analyzeFortnight(uid,true)).containsEntry("source","rules").containsKey("error").doesNotContainKey("summary");
        assertThat(ai.analyzeFortnight(uid,false)).containsEntry("disabled",true);
        verify(transport,times(2)).send(any(),argThat(body->!body.contains("不发送的标题")),anyString(),any());
    }

    @Test void disabledProviderDoesNotImpersonateAIOrBlockLocalPlanning(){
        long uid=auth.register("15109099807","Abc12345","P","Asia/Shanghai");
        configureProvider();
        db.update("update ai_config set enabled=false");
        add(uid,"整理",old);
        assertThat(assistant.preview(uid,overdue())).containsEntry("source","error").doesNotContainKey("token");
        assertThat(assistant.preview(uid,overdue(),true)).containsEntry("source","local").containsKey("token");
        add(uid,"日程",day.atTime(10,0).atZone(zone).toInstant());
        assertThat(assistant.review(uid,"day",true)).containsKey("error").doesNotContainKey("summary");
        verifyNoInteractions(transport);
    }

    AiHttpTransport.Response reply(Object obj) throws Exception {
        var body=Map.of("choices",List.of(Map.of("message",Map.of("content",json.writeValueAsString(obj)))));
        return new AiHttpTransport.Response(200,json.writeValueAsString(body));
    }
    @Test void crossDayMovesRespectCapacityAndDeadlines(){
        var now=day.atTime(9,0).atZone(zone);
        var work=new Item(1,"工作","",old,old.plusSeconds(3600),3,4,"",null,null);
        var due=new Item(2,"交付","",old,old.plusSeconds(1800),5,3,"截止时间",null,null);
        var load=new Load(18,Map.of(4,5d),Map.of(day,15d));
        var late=build(List.of(work,due),now,"overdue","balanced",65,null,LocalTime.of(8,0),LocalTime.of(20,0),load);
        assertThat(late.moves()).hasSize(1);
        assertThat(late.moves().get(0).target().atZone(zone).toLocalDate()).isEqualTo(day.plusDays(1));
        assertThat(late.kept()).extracting(Note::title).containsExactly("交付");
        assertThatThrownBy(()->Filter.parse(Map.of("from",day.toString(),"to",day.plusDays(15).toString(),"maxUrgency",5),day))
                .isInstanceOf(BusinessException.class);
    }

    @Test void replanRespectsFixedSlotsAndFatigue(){
        var now=day.atTime(9,0).atZone(zone);
        var work=new Item(1,"工作","",now.plusHours(4).toInstant(),now.plusHours(5).toInstant(),3,4,"",null,null);
        var fixed=new Item(2,"散步","",now.toInstant(),now.plusHours(1).toInstant(),3,1,"恢复时间",null,null);
        var all=List.of(work,fixed);
        var normal=build(all,now,"remaining","balanced",40,null,LocalTime.of(8,0),LocalTime.of(21,0),Load.disabled());
        assertThat(normal.moves()).hasSize(1);
        assertThat(normal.moves().get(0).target()).isEqualTo(fixed.end().plusSeconds(600));
        var tired=build(all,now,"today","balanced",82,null,LocalTime.of(8,0),LocalTime.of(21,0),Load.disabled());
        assertThat(tired.moves().get(0).target().atZone(zone).toLocalDate()).isEqualTo(day.plusDays(1));
    }
}
