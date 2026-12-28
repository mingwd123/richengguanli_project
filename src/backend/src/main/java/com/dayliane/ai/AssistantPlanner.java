package com.dayliane.ai;

import com.dayliane.common.BusinessException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Slot search is deterministic. The model can specify filters, never schedule ids or edits. */
final class AssistantPlanner {
    record Item(long id, String title, String group, Instant start, Instant end, int urgency, int level,
                String lock, Long source, Instant reminder) {
        boolean overlaps(Instant a, Instant b) { return start.isBefore(b) && end.isAfter(a); }
        Duration length() { return Duration.between(start, end); }
    }
    record Move(Item item, Instant target, String reason) {
        Instant finish() { return target.plus(item.length()); }
    }
    record Note(String title, Instant time, String reason) {}
    record Plan(List<Move> moves, List<Note> kept, int gap, boolean gentle) {}
    record Filter(LocalDate from, LocalDate to, String keyword, int maxUrgency, LocalDate target,
                  LocalTime at, LocalTime after, LocalTime before, boolean gentle) {
        private static String field(Map<?,?> m, String k) { return Objects.toString(m.get(k),"").trim(); }
        private static LocalTime time(String s) { return s.isEmpty() ? null : LocalTime.parse(s); }
        static Filter parse(Map<?,?> m, LocalDate today) {
            try {
                LocalDate from = LocalDate.parse(field(m,"from")), to = LocalDate.parse(field(m,"to"));
                String day = field(m,"target");
                LocalDate target = day.isEmpty() ? null : LocalDate.parse(day);
                int max = Integer.parseInt(field(m,"maxUrgency"));
                if (max < 1 || max > 5 || from.isBefore(today.minusDays(30)) || to.isBefore(from)
                        || to.isAfter(today.plusDays(13)) || target != null &&
                        (target.isBefore(today) || target.isAfter(today.plusDays(13)))) throw new IllegalArgumentException();
                return new Filter(from,to,field(m,"keyword"),max,target,time(field(m,"at")),
                        time(field(m,"after")),time(field(m,"before")),Boolean.TRUE.equals(m.get("gentle")));
            } catch (RuntimeException ex) {
                throw new BusinessException(400,"无法识别时间范围，请指定近 30 天内的事项和未来 14 天内的目标时间");
            }
        }
        boolean matches(Item item, ZonedDateTime start) {
            return !start.toLocalDate().isBefore(from) && !start.toLocalDate().isAfter(to)
                    && (after == null || !start.toLocalTime().isBefore(after))
                    && (before == null || start.toLocalTime().isBefore(before))
                    && item.urgency <= maxUrgency && (item.title.contains(keyword) || item.group.contains(keyword));
        }
    }

    record Load(double capacity, Map<Integer,Double> weights, Map<LocalDate,Double> days) {
        static Load disabled() {return new Load(0,Map.of(),Map.of());}
        double weight(Item item) {return weights.getOrDefault(item.level,0d);}
        double value(LocalDate day) {return days.getOrDefault(day,0d);}
    }

    record Advice(Map<Long,Integer> ranks, Set<Long> deferred) {
        static Advice empty() {return new Advice(Map.of(),Set.of());}
    }

    static Plan build(List<Item> all, ZonedDateTime now, String mode, String style, int score,
                      Filter filter, LocalTime begin, LocalTime stop, Load load) {
        return build(all,now,mode,style,score,filter,begin,stop,load,Advice.empty());
    }

    record Scope(List<Item> candidates,List<Note> kept) {}

    static Scope scope(List<Item> all, ZonedDateTime now, String mode, Filter filter) {
        var today = now.toLocalDate();
        var zone = now.getZone();
        var kept = new ArrayList<Note>();
        var candidates = new ArrayList<Item>();
        for (Item item : all) {
            ZonedDateTime start = item.start.atZone(zone);
            boolean ended = !item.end.isAfter(now.toInstant());
            boolean relevant = switch (mode) {
                case "chat" -> filter.matches(item,start);
                case "overdue" -> ended;
                case "remaining" -> start.toLocalDate().equals(today) && !ended;
                default -> start.toLocalDate().equals(today);
            };
            if (!relevant) continue;
            String why = item.lock;
            if (item.start.isBefore(now.toInstant()) && !ended && why.isEmpty()) why = "进行中";
            if (!why.isEmpty()) kept.add(new Note(item.title,item.start,why));
            else candidates.add(item);
        }
        return new Scope(candidates,kept);
    }

    static Plan build(List<Item> all, ZonedDateTime now, String mode, String style, int score,
                      Filter filter, LocalTime begin, LocalTime stop, Load load, Advice advice) {
        LocalDate today = now.toLocalDate();
        ZoneId zone = now.getZone();
        boolean gentle = "gentle".equals(style) || score >= 70 || filter != null && filter.gentle;
        int gap = gentle ? 20 : "efficient".equals(style) ? 5 : score >= 50 ? 15 : 10;
        var scope=scope(all,now,mode,filter);
        var kept=scope.kept;
        var candidates=scope.candidates;
        Comparator<Item> order = Comparator.comparingInt(Item::urgency).reversed();
        if ("deadline".equals(style)) order = Comparator.comparing(Item::start).thenComparing(order);
        else order = order.thenComparingInt(i -> gentle || score >= 50 ? i.level : -i.level);
        if (!advice.ranks.isEmpty() && !"deadline".equals(style)) {
            order = Comparator.comparingInt((Item i)->i.urgency>=4?0:1)
                    .thenComparingInt(i->advice.ranks.getOrDefault(i.id,Integer.MAX_VALUE)).thenComparing(order);
        }
        candidates.sort(order.thenComparing(Item::start).thenComparingLong(Item::id));
        var moves = new ArrayList<Move>();
        // Count every incoming item, without assuming any other outgoing move will be checked.
        Map<LocalDate,Double> reserved = new HashMap<>(load.days);
        for (Item item : candidates) {
            boolean modelDefer = item.urgency <= 3 && advice.deferred.contains(item.id);
            boolean defer = modelDefer || gentle && item.urgency <= 3 && (score >= 85 || item.level >= 4);
            LocalDate first = filter == null ? today.plusDays(defer ? 1 : 0)
                    : filter.target != null ? filter.target : item.start.atZone(zone).toLocalDate();
            LocalDate last = filter != null ? first : today.plusDays(6);
            LocalTime exact = filter == null ? null : filter.at;
            Instant target = null;
            if (moves.size() < 40) {
                for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
                    boolean incoming = !item.start.atZone(zone).toLocalDate().equals(day);
                    if (incoming && load.capacity > 0 && filter == null &&
                            reserved.getOrDefault(day,0d)+load.weight(item) > load.capacity) continue;
                    target = findSlot(item,day,now,begin,stop,exact,gap,all,moves);
                    if (target != null) break;
                }
            }
            if (target == null || target.equals(item.start)) {
                String why = target != null ? "保留原时段" : moves.size() >= 40 ? "本次最多调整 40 项" : "缺少连续空档或当日负荷过高";
                kept.add(new Note(item.title,item.start,why));
                continue;
            }
            String why = filter != null ? "按你的指令" : defer ? "降低今天的负担"
                    : !item.end.isAfter(now.toInstant()) ? "补排逾期事项"
                    : item.urgency >= 4 ? "优先处理紧急事项" : "利用空档";
            if (modelDefer) why = "AI 建议顺延";
            else if (advice.ranks.containsKey(item.id) && !"deadline".equals(style))
                why += " · AI 顺序 " + (advice.ranks.get(item.id)+1);
            if (item.reminder != null) why += " · 提醒同步移动";
            LocalDate targetDate = target.atZone(zone).toLocalDate();
            if (!targetDate.equals(item.start.atZone(zone).toLocalDate())) {
                double after = reserved.merge(targetDate,load.weight(item),Double::sum);
                if (load.capacity > 0 && after > load.capacity) why += " · 目标日负荷偏高";
            }
            moves.add(new Move(item,target,why));
        }
        moves.sort(Comparator.comparing(Move::target));
        return new Plan(moves,kept,gap,gentle);
    }

    // Keep other original slots reserved too. Any subset of a preview must be safe to apply.
    private static Instant findSlot(Item item, LocalDate day, ZonedDateTime now, LocalTime begin,
                                    LocalTime stop, LocalTime exact, int gap, List<Item> all, List<Move> moves) {
        ZoneId zone = now.getZone();
        ZonedDateTime start = day.atTime(exact == null ? begin : exact).atZone(zone);
        if (exact != null && !start.toLocalTime().equals(exact)) return null;
        Instant earliest = now.toInstant().plusSeconds(120);
        if (item.reminder != null) {
            Instant minimum = earliest.plus(Duration.between(item.reminder,item.start));
            if (minimum.isAfter(earliest)) earliest = minimum;
        }
        if (start.toInstant().isBefore(earliest)) {
            if (exact != null) return null;
            start = earliest.atZone(zone).truncatedTo(ChronoUnit.MINUTES).plusMinutes(1);
            start = start.plusMinutes((5 - start.getMinute()%5)%5);
        }
        Instant end = day.atTime(stop).atZone(zone).toInstant();
        Duration buffer = Duration.ofMinutes(gap);
        Instant slot = start.toInstant();
        while (!slot.plus(item.length()).isAfter(end) && !slot.isBefore(day.atTime(begin).atZone(zone).toInstant())) {
            Instant next = slot;
            Instant until = slot.plus(item.length()).plus(buffer);
            for (Item other : all) {
                if (other.id != item.id && other.overlaps(slot.minus(buffer), until)
                        && other.end.plus(buffer).isAfter(next)) next = other.end.plus(buffer);
            }
            for (Move move : moves) {
                if (move.target.isBefore(until) && move.finish().plus(buffer).isAfter(next))
                    next = move.finish().plus(buffer);
            }
            if (next.equals(slot)) return slot;
            if (exact != null) return null;
            slot = next;
        }
        return null;
    }
}
