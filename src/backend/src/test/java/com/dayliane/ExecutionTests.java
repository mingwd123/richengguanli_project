package com.dayliane;

import com.dayliane.auth.AuthService;
import com.dayliane.common.BusinessException;
import com.dayliane.execution.ExecutionService;
import com.dayliane.execution.ExecutionService.*;
import com.dayliane.schedule.ScheduleService;
import com.dayliane.team.TeamService;
import com.dayliane.teamtask.TeamTaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ExecutionTests {
    @Autowired AuthService auth;
    @Autowired ScheduleService schedules;
    @Autowired TeamService teams;
    @Autowired TeamTaskService tasks;
    @Autowired ExecutionService service;
    @Autowired JdbcTemplate jdbc;
    private final Sheet first = new Sheet(0, "笔记", List.of(new Step("整理", true)));
    private final Round round = new Round(1700000000000L, 25);

    private long id(Map<String,Object> row) { return ((Number) row.get("id")).longValue(); }

    @Test
    void retriesConflictsAndDelete() {
        long u = auth.register("15100000981","Abc12345","Owner","Asia/Shanghai");
        long id = id(schedules.createSchedule(u, Map.of("title","Meeting","deadlineTime","2099-06-01T09:00:00Z")));
        assertThat(service.save(u, "schedule", id, first).sheet().version()).isOne();
        assertThat(service.save(u, "schedule", id, first).conflict()).isFalse();
        var conflict = service.save(u,"schedule",id,new Sheet(0,"另一台设备", List.of()));
        assertThat(conflict.conflict()).isTrue();
        assertThat(conflict.sheet().notes()).isEqualTo(first.notes());
        assertThat(service.save(u,"schedule",id,new Sheet(1,"已合并", List.of())).sheet().version()).isEqualTo(2);
        service.append(u,"schedule",id,List.of(round,round));
        assertThat(service.append(u,"schedule",id,List.of(round)).rounds()).containsExactly(round);
        assertThatThrownBy(() -> service.read(u+1,"schedule",id)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.save(u,"schedule",id,new Sheet(2,"x".repeat(8001),List.of()))).isInstanceOf(BusinessException.class);
        schedules.deleteSchedule(id,u);
        assertThatThrownBy(() -> service.save(u,"schedule",id,first)).isInstanceOf(BusinessException.class);
        checkDeleted("schedule",id);
    }

    @Test
    void teamMembersDoNotShareNotesOrHistory() {
        long u = auth.register("15100000982","Abc12345","Manager","Asia/Shanghai");
        long member = auth.register("15100000983","Abc12345","Member","Asia/Shanghai");
        long team = id(teams.createTeam(u, "Execution"));
        teams.joinTeam(member, teams.teamDetail(team,u).get("inviteCode").toString());
        long id = id(tasks.createTeamTask(u, Map.of("teamId",team,"title","Task","assigneeUserIds",List.of(member))));
        service.save(member,"team_task",id,first);
        service.append(member,"team_task",id,List.of(round));
        assertThat(service.read(u,"team_task",id).sheet().notes()).isEmpty();
        assertThat(service.read(u,"team_task",id).rounds()).isEmpty();
        assertThatThrownBy(() -> service.read(member+1,"team_task",id)).isInstanceOf(BusinessException.class);
        tasks.deleteTeamTask(id,u);
        checkDeleted("team_task",id);
    }

    private void checkDeleted(String kind, long id) {
        for (String table : List.of("execution_sheet","execution_round"))
            assertThat(jdbc.queryForObject("select count(*) from " + table + " where target_kind=? and target_id=?",Integer.class,kind,id)).isZero();
    }
}
