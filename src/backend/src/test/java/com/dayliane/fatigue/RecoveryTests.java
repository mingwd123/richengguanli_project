package com.dayliane.fatigue;

import com.dayliane.auth.AuthService;
import com.dayliane.common.BusinessException;
import com.dayliane.schedule.ScheduleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
}
