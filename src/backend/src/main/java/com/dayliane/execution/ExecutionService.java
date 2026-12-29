package com.dayliane.execution;

import com.dayliane.common.BusinessException;
import com.dayliane.teamtask.TeamTaskService;
import com.dayliane.team.TeamSettingService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;

@Service
public class ExecutionService {
    public record Step(String label, Boolean done) {}
    public record Sheet(long version, String notes, List<Step> steps) {}
    public record Round(long startedAt, int minutes) {}
    public record Snapshot(Sheet sheet, List<Round> rounds, boolean conflict) {}

    private final JdbcTemplate jdbc;
    private final TeamTaskService teamTasks;
    private final TeamSettingService settings;
    private final ObjectMapper mapper;

    public ExecutionService(JdbcTemplate jdbc, TeamTaskService teamTasks, ObjectMapper mapper, TeamSettingService settings) {
        this.settings = settings;
        this.jdbc = jdbc;
        this.teamTasks = teamTasks;
        this.mapper = mapper;
    }

    // The parent row also serializes the first insert against another device and deletion.
    private void lockTarget(long user, String kind, long id) {
        if ("team_task".equals(kind)) {
            settings.requireEnabled();
            teamTasks.lockReadableTask(id, user);
        } else if (!"schedule".equals(kind) || jdbc.queryForList("""
                select id from schedule s where id=? and user_id=? and deleted_at is null
                and not exists (select 1 from schedule_series_exdate ex
                  where ex.series_id=s.series_id and ex.excluded_date=s.occurrence_date)
                for update
                """, Long.class, id, user).isEmpty()) {
            throw new BusinessException(404, "日程不存在或不可访问");
        }
    }

    private List<Step> decode(String json) {
        try {
            return Arrays.asList(mapper.readValue(json, Step[].class));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Sheet current(long user, String kind, long id) {
        return jdbc.query("select revision,notes,steps_json from execution_sheet where target_kind=? and target_id=? and user_id=? for update",
                (rs, i) -> new Sheet(rs.getLong(1), rs.getString(2), decode(rs.getString(3))), kind, id, user)
                .stream().findFirst().orElse(new Sheet(0, "", List.of()));
    }

    private List<Round> history(long user, String kind, long id) {
        return jdbc.query("select started_ms,minutes from execution_round where target_kind=? and target_id=? and user_id=? order by started_ms desc",
                (rs, i) -> new Round(rs.getLong(1), rs.getInt(2)), kind, id, user);
    }

    @Transactional
    public Snapshot read(long user, String kind, long id) {
        lockTarget(user, kind, id);
        return new Snapshot(current(user, kind, id), history(user, kind, id), false);
    }

    @Transactional
    public Snapshot save(long user, String kind, long id, Sheet draft) {
        if (draft.version < 0 || draft.notes == null || draft.notes.length() > 8000 ||
                draft.steps == null || draft.steps.size() > 100 || draft.steps.stream().anyMatch(s ->
                s == null || s.done == null || s.label == null || s.label.isBlank() || s.label.length() > 200)) {
            throw new BusinessException(400, "清单或笔记格式不正确");
        }
        lockTarget(user, kind, id);
        Sheet old = current(user, kind, id);
        // A lost response may lead to retrying an already committed draft.
        if (draft.notes.equals(old.notes) && draft.steps.equals(old.steps)) {
            return new Snapshot(old, history(user, kind, id), false);
        }
        if (draft.version != old.version) return new Snapshot(old, history(user, kind, id), true);
        String steps;
        try {
            steps = mapper.writeValueAsString(draft.steps);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
        if (old.version == 0) {
            jdbc.update("insert into execution_sheet(target_kind,target_id,user_id,revision,notes,steps_json) values(?,?,?,1,?,?)",
                    kind, id, user, draft.notes, steps);
        } else {
            jdbc.update("update execution_sheet set revision=revision+1, notes=?,steps_json=? where target_kind=? and target_id=? and user_id=?",
                    draft.notes, steps, kind, id, user);
        }
        return new Snapshot(new Sheet(old.version + 1, draft.notes, draft.steps), history(user, kind, id), false);
    }

    @Transactional
    public Snapshot append(long user, String kind, long id, List<Round> rounds) {
        if (rounds.isEmpty() || rounds.size() > 100) throw new BusinessException(400, "每次提交 1 至 100 条记录");
        lockTarget(user, kind, id);
        long latest = System.currentTimeMillis() + 300000;
        for (Round round : rounds) {
            if (round == null || round.startedAt <= 0 || round.startedAt > latest || round.minutes < 1 || round.minutes > 1440)
                throw new BusinessException(400, "专注记录格式不正确");
            if (jdbc.queryForList("select started_ms from execution_round where target_kind=? and target_id=? and user_id=? and started_ms=? for update",
                    Long.class, kind, id, user, round.startedAt).isEmpty()) {
                jdbc.update("insert into execution_round(target_kind,target_id,user_id,started_ms,minutes) values(?,?,?,?,?)",
                        kind, id, user, round.startedAt, round.minutes);
            }
        }
        return new Snapshot(current(user, kind, id), history(user, kind, id), false);
    }
}
