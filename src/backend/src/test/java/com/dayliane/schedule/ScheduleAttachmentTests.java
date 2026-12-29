package com.dayliane.schedule;

import com.dayliane.auth.AuthService;
import com.dayliane.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScheduleAttachmentTests {
    @Autowired MockMvc mvc;
    @Autowired AuthService auth;
    @Autowired ScheduleAttachmentService service;
    @Autowired ScheduleService schedules;
    @Autowired JdbcTemplate jdbc;

    @Test
    void createDownloadAndDelete() {
        long user = auth.register("15100000971","Abc12345","Test","Asia/Shanghai");
        var form = Map.<String,Object>of("title","Meeting","deadlineTime","2099-06-01T09:00:00Z");
        var file = new MockMultipartFile("files","会议.txt","text/plain","notes".getBytes());
        var invalid = new MockMultipartFile("files","wrong.png","image/png","wrong".getBytes());
        assertThatThrownBy(() -> service.create(user,form,List.of(file,invalid))).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("select count(*) from schedule where user_id=?",Integer.class,user)).isZero();
        var schedule = service.create(user,form,List.of(file));
        long id = ((Number)schedule.get("id")).longValue();
        var list = service.list(user,id);
        assertThat(list).hasSize(1);
        long attachment = list.get(0).id();
        assertThat(service.download(user,id,attachment).bytes()).isEqualTo("notes".getBytes());
        assertThat(service.list(user+1,id)).isEmpty();
        assertThatThrownBy(() -> service.download(user+1,id,attachment)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.append(user+1,id,List.of(file))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.remove(user+1,id,attachment)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.append(user,id,List.of(file,invalid))).isInstanceOf(BusinessException.class);
        assertThat(service.list(user,id)).hasSize(1);
        schedules.deleteSchedule(id,user);
        assertThat(service.list(user,id)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from schedule_attachment where user_id=?",Integer.class,user)).isZero();
    }

    @Test
    void uploadAndFetchByHttp() throws Exception {
        auth.register("15100000972","Abc12345","Test Files","Asia/Shanghai");
        String token = "Bearer " + auth.login("15100000972","Abc12345","127.0.0.1").get("accessToken");
        var mapper = new ObjectMapper();
        var form = new MockMultipartFile("schedule","schedule.json","application/json",mapper.writeValueAsBytes(
                Map.of("title","demo","deadlineTime","2099-06-01T09:00:00Z")));
        byte[] image = java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=");
        var photo = new MockMultipartFile("files","图片.png","image/png",image);
        var notes = new MockMultipartFile("files","说明.md","text/plain","demo".getBytes());
        var created = mvc.perform(multipart("/api/v1/schedules/with-attachments").file(form).file(photo).file(notes)
                        .header("Authorization",token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn();
        long id = mapper.readTree(created.getResponse().getContentAsByteArray()).at("/data/id").asLong();
        String path = "/api/v1/schedules/" + id + "/attachments";
        var list = mvc.perform(get(path).header("Authorization",token))
                .andExpect(jsonPath("$.data[0].mime").value("image/png"))
                .andExpect(jsonPath("$.data[1].name").value("说明.md")).andReturn();
        long fileId = mapper.readTree(list.getResponse().getContentAsByteArray()).at("/data/0/id").asLong();
        mvc.perform(get(path + "/" + fileId).header("Authorization",token))
                .andExpect(status().isOk()).andExpect(content().bytes(image))
                .andExpect(header().string("X-Content-Type-Options","nosniff"));
        mvc.perform(multipart(path).file(notes).header("Authorization",token))
                .andExpect(jsonPath("$.data[2].name").value("说明.md"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path + "/" + fileId)
                        .header("Authorization",token)).andExpect(jsonPath("$.data").value(true));
        assertThat(service.list(((Number)auth.requireUser(token)).longValue(),id)).hasSize(2);
    }

    @Test
    void seriesSharesFilesWithoutCopyingThem() {
        long user = auth.register("15100000973","Abc12345","Repeat Files","UTC");
        var day = java.time.LocalDate.now(java.time.ZoneOffset.UTC);
        var form = Map.<String,Object>of("title","Daily","deadlineTime",day + "T12:00:00Z","rrule","FREQ=DAILY");
        var file = new MockMultipartFile("files","notes.txt","text/plain","notes".getBytes());
        var created = service.create(user,form,List.of(file));
        String series = (String) created.get("seriesId");
        schedules.materializeForRange(user,day,day.plusDays(2));
        long other = jdbc.queryForObject("select max(id) from schedule where user_id=? and series_id=? and id<>?",
                Long.class,user,series,created.get("id"));
        assertThat(service.list(user,other)).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from schedule_attachment where user_id=?",Integer.class,user)).isOne();
        long first = ((Number)created.get("id")).longValue();
        var shared = service.append(user,other,List.of(file,file,file,file));
        assertThat(service.list(user,first)).hasSize(5);
        assertThatThrownBy(() -> service.append(user,first,List.of(file))).isInstanceOf(BusinessException.class);
        service.remove(user, first, shared.get(4).id());
        assertThat(service.list(user,other)).hasSize(4);
        schedules.deleteSeries(user,series,Map.of());
        assertThat(service.list(user,other)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from schedule_attachment where user_id=?",Integer.class,user)).isZero();
    }
}
