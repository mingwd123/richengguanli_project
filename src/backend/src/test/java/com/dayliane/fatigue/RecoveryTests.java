package com.dayliane.fatigue;

import com.dayliane.auth.AuthService;
import com.dayliane.common.BusinessException;
import com.dayliane.schedule.ScheduleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RecoveryTests {
    @Autowired AuthService auth;
    @Autowired ScheduleService schedules;
    @Autowired FatigueService fatigue;
    @Autowired JdbcTemplate jdbc;

    @Test void recoveryIsReversibleAndDoesNotAddLoad() {
        long uid=auth.register("15109099921","Abc12345","Recovery","Asia/Shanghai");
        var body=Map.<String,Object>of("title","散步","timeType","point_event","startTime",Instant.now().toString(),"recoveryType","walk_stretch","expectedMinutes",20);
        var row=schedules.createSchedule(uid,body);
        long id=((Number)row.get("id")).longValue();
        assertThat(row.get("recoveryType")).isEqualTo("walk_stretch");
        assertThat(fatigue.daily(uid)).containsEntry("predictedScore",0).containsEntry("recoveryCount",0);
        schedules.setScheduleStatus(id,uid,"completed");
        var result=fatigue.daily(uid);
        assertThat(result).containsEntry("recoveryCount",1).containsEntry("recoveryMinutes",20).containsEntry("actualLoadScore",0);
        assertThat(result.get("topContributors")).isEqualTo(List.of());
        assertThatThrownBy(()-> schedules.updateSchedule(id,uid,Map.of("recoveryType","sleep"))).isInstanceOf(BusinessException.class);
        schedules.setScheduleStatus(id,uid,"pending");
        assertThat(fatigue.daily(uid)).containsEntry("recoveryCount",0);
        schedules.updateSchedule(id,uid,Map.of("recoveryType",""));
        assertThat((int)fatigue.daily(uid).get("predictedScore")).isPositive();
        var invalid=new HashMap<>(body);
        invalid.put("rrule","FREQ=DAILY");
        assertThatThrownBy(()->schedules.createSchedule(uid,invalid)).isInstanceOf(BusinessException.class);
    }
    @Test void manualEntriesArePrivateAndBounded() {
        long uid=auth.register("15109099922","Abc12345","Recovery","UTC");
        long other=auth.register("15109099923","Abc12345","Other","UTC");
        fatigue.logRecovery(uid,Map.of("type","sleep","minutes",420));
        var day=fatigue.logRecovery(uid,Map.of("type","nap","minutes",90));
        assertThat(day.get("recoveryLoad").toString()).isEqualTo("0.50");
        long id=fatigue.recoveries(uid,null,null).get(0).id();
        assertThat(fatigue.recoveries(other,null,null)).isEmpty();
        assertThatThrownBy(()->fatigue.removeRecovery(other,id)).isInstanceOf(BusinessException.class);
        fatigue.removeRecovery(uid,id);
        assertThat(fatigue.recoveries(uid,null,null)).hasSize(1);
        assertThatThrownBy(()->fatigue.logRecovery(uid,Map.of("type","other","minutes",20,"localDate","2000-01-01"))).isInstanceOf(BusinessException.class);
    }

    @Test void recoveryUsesLatestRatingAndIsReversible() {
        long uid=auth.register("15109099924","Abc12345","Dynamic","UTC");
        fatigue.submitSurvey(uid,Map.of("score",72));
        long id=((Number)schedules.createSchedule(uid,Map.of("title","Walk","timeType","point_event",
                "startTime",Instant.now().toString(),"recoveryType","walk_stretch","expectedMinutes",30)).get("id")).longValue();
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",72);
        schedules.setScheduleStatus(id,uid,"completed");
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",65).containsEntry("actualLoadScore",0);
        assertThat(fatigue.planningSignals(uid)).containsEntry("prioritizeBreak",false);
        schedules.setScheduleStatus(id,uid,"pending");
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",72);
        schedules.setScheduleStatus(id,uid,"completed");
        fatigue.submitSurvey(uid,Map.of("score",60));
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",60);
        var manual=Map.<String,Object>of("type","nap","minutes",30,"requestKey","test_request1");
        fatigue.logRecovery(uid,manual);
        assertThat(fatigue.logRecovery(uid,manual)).containsEntry("dynamicScore",60).containsEntry("recoveryCount",2);
        assertThat(fatigue.recoveryFeedback(uid,"schedule",id,"better")).isTrue();
        assertThatThrownBy(()->fatigue.recoveryFeedback(uid+1,"schedule",id,"better")).isInstanceOf(BusinessException.class);
    }

    @Test void progressAfterSurveyCountsOnlyTheNewIncrement() {
        long uid=auth.register("15109099925","Abc12345","Progress","UTC");
        long id=((Number)schedules.createSchedule(uid,Map.of("title","Project","timeType","deadline_task",
                "deadlineTime",Instant.now().plusSeconds(3600).toString(),"progressTrackingEnabled",true)).get("id")).longValue();
        schedules.submitScheduleProgress(id,uid,Map.of("cumulativeProgress",50,"fatigueLevel",3));
        fatigue.submitSurvey(uid,Map.of("score",40));
        // Simulate a clock that has not caught up with the preceding rating.
        long boundary = System.currentTimeMillis() + 60_000;
        jdbc.update("update fatigue_survey set rated_at_ms=? where user_id=?", boundary, uid);
        assertThat(fatigue.progressEventTime(uid, LocalDate.now(ZoneOffset.UTC))).isEqualTo(boundary + 1);
        schedules.submitScheduleProgress(id,uid,Map.of("cumulativeProgress",100,"fatigueLevel",3));
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",46);
        fatigue.submitSurvey(uid,Map.of("score",55));
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",55);
    }

    @Test void replaysInOrderWithClampingAndNoResetOfDailyDecay() {
        var day=LocalDate.now();
        var activities=List.of(new Recovery.Entry(1,"schedule",day,"walk_stretch",30,1,1L,null),
                new Recovery.Entry(2,"schedule",day,"nap",30,4,4L,null));
        var events=List.of(new DynamicFatigue.Event(3,"work",90),new DynamicFatigue.Event(2,"work",20));
        var state=DynamicFatigue.calculate(events,activities,60,2,Map.of());
        assertThat(state.score()).isEqualTo(93);
        assertThat(state.relief()).isEqualTo(7);
        assertThat(state.dailyRelief()).isEqualTo(14);
        assertThat(DynamicFatigue.calculate(List.of(),activities,null,0,Map.of()).score()).isZero();
        assertThat(DynamicFatigue.calculate(events,activities,null,0,Map.of()).score()).isEqualTo(93);
    }

    @Test void manualTimeControlsReplayAndFeedbackOnlyAffectsFollowingDays() {
        long uid=auth.register("15109099926","Abc12345","Feedback","UTC");
        LocalDate today=LocalDate.now(ZoneOffset.UTC);
        String yesterday=today.minusDays(1).toString();
        for(int i=0;i<3;i++){
            fatigue.logRecovery(uid,Map.of("localDate",yesterday,"minutes",30,"type","walk_stretch","time","10:00"));
        }
        for(var entry:fatigue.recoveries(uid,yesterday,yesterday))
            fatigue.recoveryFeedback(uid,"manual",entry.id(),"better");
        fatigue.submitSurvey(uid,Map.of("score",50));
        assertThat(fatigue.logRecovery(uid,Map.of("type","nap","minutes",30,"time","00:00")))
                .containsEntry("dynamicScore",50);
        var state=(DynamicFatigue.State)fatigue.daily(uid).get("dynamic");
        assertThat(state.dailyRelief()).isEqualTo(12);
        assertThat(state.relief()).isZero();
        long id=fatigue.recoveries(uid,null,null).get(0).id();
        fatigue.removeRecovery(uid,id);
        long schedule=((Number)schedules.createSchedule(uid,Map.of("title","walk","startTime",Instant.now().toString(),
                "timeType","point_event","expectedMinutes",30,"recoveryType","walk_stretch")).get("id")).longValue();
        schedules.setScheduleStatus(schedule,uid,"completed");
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",42);
        schedules.deleteSchedule(schedule,uid);
        assertThat(fatigue.daily(uid)).containsEntry("dynamicScore",50);
    }

    @Test void respectsCapAndKeepsEarlierBreaksFromReducingLaterWork() {
        var day=LocalDate.now();
        var morning=new Recovery.Entry(1,"schedule",day,"walk_stretch",30,1,1L,null);
        var work=List.of(new DynamicFatigue.Event(2,"work",20));
        var replay=DynamicFatigue.calculate(work,List.of(morning),null,0,Map.of());
        assertThat(replay.dailyRelief()).isEqualTo(7);
        assertThat(replay.score()).isEqualTo(20);
        assertThat(replay.relief()).isZero();
        var rest=new ArrayList<Recovery.Entry>();
        for(long i=1;i<=8;i++)rest.add(new Recovery.Entry(i,"manual",day,"nap",55,i,i,null));
        var capped=DynamicFatigue.calculate(List.of(),rest,90,0,Map.of());
        assertThat(capped.dailyRelief()).isEqualTo(25);
        assertThat(capped.score()).isEqualTo(65);
    }
}
