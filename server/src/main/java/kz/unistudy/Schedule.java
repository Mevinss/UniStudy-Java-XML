package kz.unistudy;

import static kz.unistudy.Input.*;
import static kz.unistudy.Store.*;

import java.time.LocalDate;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Transactional
class Schedule {
  final Store s;

  Schedule(Store s) {
    this.s = s;
  }

  static final String SELECT =
      "SELECT"
          + " l.id,l.subject_id,l.teacher_id,l.group_id,l.date,l.start_time,l.end_time,l.room,l.kind,l.week,l.source,sub.name"
          + " AS subject_name,t.full_name AS teacher_name,g.name AS group_name FROM schedule l JOIN"
          + " subjects sub ON sub.id=l.subject_id JOIN users t ON t.id=l.teacher_id JOIN groups g"
          + " ON g.id=l.group_id";
  static final String KEYS =
      "subject_id teacher_id group_id date start_time end_time room kind week";

  @GetMapping("/schedule")
  Object schedule(@RequestParam String from_date, @RequestParam String to_date) {
    var u = s.user();
    var start = date(from_date);
    var end = date(to_date);
    if (start.compareTo(end) > 0) throw ApiError.invalid();
    var query = SELECT + " WHERE l.date BETWEEN ? AND ?";
    var order = " ORDER BY l.date,l.start_time,l.id";
    if (role(u, "teacher"))
      return s.rows(query + " AND l.teacher_id=?" + order, start, end, u.get("id"));
    if (role(u, "student"))
      return s.rows(query + " AND l.group_id=?" + order, start, end, u.get("group_id"));
    return s.rows(query + order, start, end);
  }

  Map<String, Object> values(Map<String, Object> b) {
    var subject = s.get("subjects", id(b.get("subject_id")));
    var teacher = s.get("users", id(b.get("teacher_id")));
    int group = id(b.get("group_id"));
    s.get("groups", group);
    if (!role(teacher, "teacher")
        || !yes(teacher.get("active"))
        || !yes(teacher.get("approved"))
        || !s.list(subject, "group_ids").contains(group)
        || !s.list(subject, "teacher_ids").contains(teacher.get("id"))) throw ApiError.invalid();
    var start = clock(b.get("start_time"));
    var end = clock(b.get("end_time"));
    if (start.compareTo(end) >= 0) throw ApiError.invalid();
    var room = str(b, "room", 1, 120, true);
    return fields(
        "subject_id",
        subject.get("id"),
        "teacher_id",
        teacher.get("id"),
        "group_id",
        group,
        "date",
        date(b.get("date")),
        "start_time",
        start,
        "end_time",
        end,
        "room",
        room,
        "room_key",
        fold(room).replaceAll("(?U)\\s+", " ").strip(),
        "kind",
        str(b, "kind", 1, 30, true),
        "week",
        num(b.get("week"), 1, 15),
        "source",
        "manual");
  }

  void conflict(Map<String, Object> v, int except) {
    if (s.find(
            "SELECT id FROM schedule WHERE id<>? AND date=? AND start_time<? AND end_time>? AND"
                + " (teacher_id=? OR group_id=? OR room_key=?) LIMIT 1",
            except,
            v.get("date"),
            v.get("end_time"),
            v.get("start_time"),
            v.get("teacher_id"),
            v.get("group_id"),
            v.get("room_key"))
        != null)
      throw new ApiError(409, v.get("date") + ": оқытушы, топ немесе аудитория бос емес.");
  }

  @PostMapping("/schedule")
  Object create(@RequestBody Map<String, Object> b) {
    s.admin();
    keys(b, KEYS + " repeat_weeks");
    var v = values(b);
    int count = num(b.getOrDefault("repeat_weeks", 1), 1, 15), week = (int) v.get("week");
    if (week + count - 1 > 15) throw ApiError.invalid();
    var start = LocalDate.parse((String) v.get("date"));
    var out = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < count; i++) {
      var day = start.plusWeeks(i);
      if (day.getYear() > 9999) throw ApiError.invalid();
      v.put("date", day.toString());
      v.put("week", week + i);
      conflict(v, -1);
      int id = s.insert("schedule", v);
      out.add(s.find(SELECT + " WHERE l.id=?", id));
    }
    return out;
  }

  @PatchMapping("/schedule/{id}")
  Object edit(@PathVariable int id, @RequestBody Map<String, Object> b) {
    s.admin();
    s.get("schedule", id);
    keys(b, KEYS);
    var v = values(b);
    conflict(v, id);
    s.update("schedule", id, v);
    return s.find(SELECT + " WHERE l.id=?", id);
  }

  @DeleteMapping("/schedule/{id}")
  Object remove(@PathVariable int id) {
    s.admin();
    s.get("schedule", id);
    s.db.update("DELETE FROM schedule WHERE id=?", id);
    return OK;
  }
}
