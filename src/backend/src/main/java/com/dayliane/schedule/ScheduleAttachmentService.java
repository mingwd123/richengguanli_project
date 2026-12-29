package com.dayliane.schedule;

import com.dayliane.common.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipInputStream;

@Service
public class ScheduleAttachmentService {
    private static final int MB = 1024 * 1024;
    // UUIDs are ASCII. Older installations may use different collations for the two tables.
    private static final String ACCESS = """
          FROM schedule_attachment a JOIN schedule s
            ON s.user_id=a.user_id AND (a.schedule_id=s.id OR cast(a.series_id as binary(36))=cast(s.series_id as binary(36)))
          WHERE s.id=? AND s.user_id=? AND s.deleted_at IS NULL
          """;
    private final ScheduleService schedules;
    private final JdbcTemplate jdbc;

    public ScheduleAttachmentService(ScheduleService schedules, JdbcTemplate jdbc) {
        this.schedules = schedules;
        this.jdbc = jdbc;
    }

    public record Info(long id, String name, String mime, int size) {}
    public record Download(String name, byte[] bytes) {}

    @Transactional
    public Map<String,Object> create(long userId, Map<String,Object> form, List<MultipartFile> files) {
        if (files.isEmpty() || files.size() > 5 || files.stream().mapToLong(MultipartFile::getSize).sum() > 10L * MB)
            throw new BusinessException(400, "最多选择 5 个文件，合计不超过 10 MB");
        var schedule = schedules.createSchedule(userId, form);
        store(userId, schedule.get("id"), schedule.get("seriesId"), files);
        return schedule;
    }

    // Different occurrences share one quota. Serialize changes for the owner, then lock the live schedule.
    private String lockSchedule(long userId, long scheduleId) {
        jdbc.queryForList("select id from `user` where id=? for update", Long.class, userId);
        return jdbc.query("select series_id from schedule where id=? and user_id=? and deleted_at is null for update",
                rs -> {
                    if (!rs.next()) throw new BusinessException(404, "日程不存在");
                    return rs.getString(1);
                }, scheduleId, userId);
    }

    @Transactional
    public List<Info> append(long userId, long scheduleId, List<MultipartFile> files) {
        String seriesId = lockSchedule(userId, scheduleId);
        var current = list(userId, scheduleId);
        if (files.isEmpty() || current.size() + files.size() > 5 ||
                current.stream().mapToLong(Info::size).sum() + files.stream().mapToLong(MultipartFile::getSize).sum() > 10L * MB)
            throw new BusinessException(400, "最多 5 个附件，合计不超过 10 MB");
        store(userId, scheduleId, seriesId, files);
        return list(userId, scheduleId);
    }

    @Transactional
    public void remove(long userId, long scheduleId, long fileId) {
        String seriesId = lockSchedule(userId, scheduleId);
        int count = jdbc.update("delete from schedule_attachment where id=? and user_id=? and (schedule_id=? or series_id=?)",
                fileId, userId, scheduleId, seriesId);
        if (count == 0) throw new BusinessException(404, "附件不存在");
    }

    private void store(long userId, Object scheduleId, Object seriesId, List<MultipartFile> files) {
        for (var file : files) {
            String name = file.getOriginalFilename();
            if (name == null || name.isBlank() || name.length() > 200 || name.contains("/") || name.indexOf(92) >= 0
                    || name.codePoints().anyMatch(Character::isISOControl) || name.contains(":"))
                throw new BusinessException(400, "文件名无效，请重命名后重试");
            if (file.isEmpty() || file.getSize() > 5L * MB)
                throw new BusinessException(400, "附件不能为空，单个文件最大 5 MB");
            try {
                byte[] bytes = file.getBytes();
                String mime = validate(name, bytes);
                jdbc.update("INSERT INTO schedule_attachment(user_id,schedule_id,series_id,filename,mime_type,size_bytes,file_data) VALUES (?,?,?,?,?,?,?)",
                        userId, scheduleId, seriesId, name, mime, bytes.length, bytes);
            } catch (IOException ex) {
                throw new BusinessException(400, "无法读取附件，请检查文件格式");
            }
        }
    }

    public List<Info> list(long userId, long scheduleId) {
        return jdbc.query("SELECT a.id,a.filename,a.mime_type,a.size_bytes " + ACCESS + " ORDER BY a.id",
                (rs,i) -> new Info(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getInt(4)), scheduleId,userId);
    }

    public Download download(long userId, long scheduleId, long id) {
        return jdbc.query("SELECT a.filename,a.file_data " + ACCESS + " AND a.id=?",
                (rs,i) -> new Download(rs.getString(1),rs.getBytes(2)), scheduleId,userId,id)
                .stream().findFirst().orElseThrow(() -> new BusinessException(404, "附件不存在"));
    }

    private static String validate(String name, byte[] bytes) throws IOException {
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (name.lastIndexOf('.') < 1) throw new BusinessException(400, "请保留文件扩展名");
        if (List.of("jpg","jpeg","png","webp").contains(ext)) {
            String format = ext.equals("jpg") ? "jpeg" : ext;
            try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var readers = ImageIO.getImageReaders(stream);
                if (readers.hasNext()) {
                    var reader = readers.next();
                    try {
                        reader.setInput(stream);
                        if (format.equalsIgnoreCase(reader.getFormatName())) {
                            if ((long)reader.getWidth(0) * reader.getHeight(0) > 25000000)
                                throw new BusinessException(400, "图片不能超过 2500 万像素");
                            return "image/" + format;
                        }
                    } finally { reader.dispose(); }
                }
            }
        }
        if (ext.equals("pdf") && bytes.length >= 5 && new String(bytes,0,5,StandardCharsets.US_ASCII).equals("%PDF-"))
            return "application/pdf";
        if (List.of("txt","md","csv").contains(ext)) {
            for (byte b : bytes) if (b == 0) throw new BusinessException(400, "请使用普通文本文件");
            return "text/plain";
        }
        if (List.of("doc","xls","ppt").contains(ext) && bytes.length >= 8 &&
                java.nio.ByteBuffer.wrap(bytes).getLong() == 0xD0CF11E0A1B11AE1L) return "application/octet-stream";
        if (List.of("docx","xlsx","pptx").contains(ext)) {
            String part = switch (ext) {
                case "docx" -> "word/document.xml";
                case "xlsx" -> "xl/workbook.xml";
                default -> "ppt/presentation.xml";
            };
            try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                byte[] buffer = new byte[8192];
                long remaining = 32L * MB;
                for (int i=0; i<1000; i++) {
                    var entry = zip.getNextEntry();
                    if (entry == null) break;
                    if (part.equals(entry.getName())) return "application/octet-stream";
                    int n;
                    while ((n=zip.read(buffer)) != -1) {
                        remaining -= n;
                        if (remaining < 0) throw new BusinessException(400, "文档解压后过大");
                    }
                }
            }
        }
        throw new BusinessException(400, "附件格式不支持或文件内容与扩展名不符");
    }
}
