package com.dayliane.schedule;

import com.dayliane.admin.AdminAnalyticsService;
import com.dayliane.admin.AdminService;
import com.dayliane.admin.AnalyticsRange;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "DAYLIANE_TEST_MYSQL_URL", matches = ".+")
class MySqlFlywayMigrationPathTests {

    @Test
    void productionSessionWritesUtcEvenOnLocalTimeHosts() throws Exception {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-prod.yml"));
        String template = yaml.getObject().getProperty("spring.datasource.url");
        String adminUrl = requiredEnvironment("DAYLIANE_TEST_MYSQL_URL");
        String url = adminUrl + (adminUrl.contains("?") ? "&" : "?")
                + template.substring(template.indexOf('?') + 1);
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(url,
                requiredEnvironment("DAYLIANE_TEST_MYSQL_USERNAME"),
                System.getenv().getOrDefault("DAYLIANE_TEST_MYSQL_PASSWORD", "")));
        assertThat(jdbc.queryForObject("select @@session.time_zone", String.class)).isIn("+00:00", "UTC");
        assertThat(jdbc.queryForObject("select now() = utc_timestamp()", Boolean.class)).isTrue();
        var day = LocalDate.of(2024, 3, 8);
        var range = new AnalyticsRange(day, day);
        assertThat(jdbc.queryForList("""
                select date_format(ts, '%Y-%m-%d %H:%i:%s') from (
                    select cast('2024-03-07 23:59:59' as datetime) ts
                    union all select cast('2024-03-08 00:00:00' as datetime)
                    union all select cast('2024-03-08 23:59:59' as datetime)
                    union all select cast('2024-03-09 00:00:00' as datetime)
                ) events where ts >= ? and ts < ? order by ts
                """, String.class, range.start(), range.end()))
                .containsExactly("2024-03-08 00:00:00", "2024-03-08 23:59:59");
    }

    @Test
    void productionMigrationsUpgradeVersion22SchemaThroughLatestVersion() throws Exception {
        String adminUrl = requiredEnvironment("DAYLIANE_TEST_MYSQL_URL");
        String username = requiredEnvironment("DAYLIANE_TEST_MYSQL_USERNAME");
        String password = System.getenv().getOrDefault("DAYLIANE_TEST_MYSQL_PASSWORD", "");
        String database = "dayliane_flyway_" + UUID.randomUUID().toString().replace("-", "");
        String databaseUrl = databaseUrl(adminUrl, database);

        try {
            executeAdmin(adminUrl, username, password,
                    "create database `" + database + "` character set utf8mb4 collate utf8mb4_0900_ai_ci");

            Flyway throughVersion22 = flyway(databaseUrl, username, password, "22");
            assertThat(throughVersion22.migrate().migrationsExecuted).isEqualTo(22);
            assertThat(throughVersion22.info().current().getVersion().getVersion()).isEqualTo("22");

            Flyway throughLatest = flyway(databaseUrl, username, password, null);
            assertThat(throughLatest.migrate().migrationsExecuted).isEqualTo(31);
            assertThat(throughLatest.info().current().getVersion().getVersion()).isEqualTo("53");

            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(databaseUrl, username, password));
            assertThat(jdbc.queryForObject("select enabled from community_setting where id=1", Boolean.class)).isFalse();
            assertThat(columnCount(jdbc, database, "community_import", "schedule_ids")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_comment", "reply_to")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_checkin", "local_day")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_post", "featured")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_report", "subject_id")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_case", "subject_id")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_checkin", "local_day")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_post", "post_kind")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_image", "review_state")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "community_report_image", "image_data")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "team_task", "time_type")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "team_task_assignee", "completed_fatigue_weight")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "team_task_assignee", "completed_fatigue_weight_snapshot")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "active_team_task_id")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "source_type")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "source_team_task_id")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "follow_team_time")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "rrule")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "user", "subscribe_token")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "user", "ai_record_enabled")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "progress_tracking_enabled")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "progress_percent")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "progress_completed_date")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule_progress_daily", "completed_load")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "ticket", "ticket_no")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "ticket", "duplicate_of_id")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "ticket_setting", "enabled")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "team_setting", "enabled")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "ticket_message", "visibility")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "ticket_attachment", "storage_key")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "ticket_idempotency", "idempotency_key")).isEqualTo(1);
            assertThat(jdbc.queryForObject("select enabled from ticket_setting where id=1", Boolean.class)).isFalse();
            assertThat(columnCount(jdbc, database, "ai_usage_log", "estimated_cost")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "ai_usage_log", "input_tokens")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "security_event", "risk_level")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "user_activity_daily", "activity_date")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "expected_minutes")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "schedule", "fatigue_level_source")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "fatigue_survey", "duration_snapshot")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "user_fatigue_profile", "initial_capacity_source")).isEqualTo(1);
            assertThat(columnCount(jdbc, database, "fatigue_daily_summary", "capacity_snapshot")).isEqualTo(1);
            assertThat(jdbc.queryForObject("select enabled from ai_quota_setting where id=1", Boolean.class)).isFalse();
            verifyUtcReporting(jdbc);
        } finally {
            executeAdmin(adminUrl, username, password, "drop database if exists `" + database + "`");
        }
    }

    @SuppressWarnings("unchecked")
    private void verifyUtcReporting(JdbcTemplate jdbc) {
        jdbc.update("update admin_analytics_state set started_at='2024-03-07 23:59:59' where id=1");
        jdbc.update("insert into `user` (email,password_hash,nickname,timezone,status,created_at) "
                + "values ('utc-review@example.invalid','disabled','UTC','Asia/Shanghai','disabled','2024-03-08 23:59:59')");
        jdbc.update("insert into security_event(event_type,ip_address,ip_segment,risk_level,reason,created_at) "
                + "values ('login_failure','127.0.0.1','127.0.0.0/24','high','frequent_failures','2024-03-08 23:59:59')");
        var analytics = new AdminAnalyticsService(jdbc);
        var day = LocalDate.of(2024, 3, 8);
        var range = new AnalyticsRange(day, day);
        var retention = analytics.view("ops", "retention", range, 1, 20);
        var cohort = ((List<Map<String, Object>>) retention.get("items")).get(0);
        assertThat(cohort).containsEntry("cohort", 1).containsEntry("dau", 0);
        assertThat(retention.get("trackingStartedAt")).isEqualTo("2024-03-07T23:59:59Z");
        var risks = analytics.anomalies(range, 1, 20, null);
        var event = ((List<Map<String, Object>>) risks.get("items")).get(0);
        assertThat(event.get("createdAt")).isEqualTo("2024-03-08T23:59:59Z");

        // Only the event at the inclusive seven-day boundary should appear in the user list.
        var start = LocalDate.now(ZoneOffset.UTC).minusDays(6).atStartOfDay();
        for (var time : List.of(start.minusSeconds(1), start)) {
            jdbc.update("insert into security_event(user_id,event_type,ip_address,ip_segment,risk_level,reason,created_at) "
                    + "select id,'login_failure','127.0.0.1','127.0.0.0/24','high','frequent_failures',? "
                    + "from `user` where email='utc-review@example.invalid'", time);
        }
        var admin = new AdminService(jdbc, null, null, null, null);
        var users = admin.adminList("users", 1, 20, "utc-review@example.invalid", null, null, null);
        var row = ((List<Map<String, Object>>) users.get("list")).get(0);
        assertThat(row).containsEntry("riskCount", 1L).containsEntry("riskLevel", "high");
    }

    private Flyway flyway(String url, String username, String password, String target) {
        var configuration = Flyway.configure()
                .dataSource(url, username, password)
                .locations("classpath:db/migration");
        if (target != null) configuration.target(target);
        return configuration.load();
    }

    private int columnCount(JdbcTemplate jdbc, String database, String table, String column) {
        Integer count = jdbc.queryForObject(
                "select count(*) from information_schema.columns where table_schema=? and table_name=? and column_name=?",
                Integer.class, database, table, column);
        return count == null ? 0 : count;
    }

    private void executeAdmin(String url, String username, String password, String sql) throws Exception {
        try (Connection connection = DriverManager.getConnection(url, username, password);
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private String databaseUrl(String adminUrl, String database) {
        int query = adminUrl.indexOf('?');
        String base = query < 0 ? adminUrl : adminUrl.substring(0, query);
        String suffix = query < 0 ? "" : adminUrl.substring(query);
        // The admin URL may already select a catalog such as /mysql.
        int slash = base.indexOf('/', "jdbc:mysql://".length());
        return (slash < 0 ? base : base.substring(0, slash)) + "/" + database + suffix;
    }

    private String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
