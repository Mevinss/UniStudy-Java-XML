package kz.unistudy;

import static kz.unistudy.Input.*;
import static kz.unistudy.Store.*;

import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Transactional
class Gradebook {
  final Store s;

  Gradebook(Store s) {
    this.s = s;
  }

  void scope(Map<String, Object> u, Object subject, Object group) {
    var row = s.subject(u, subject);
    if (!s.list(row, "group_ids").contains(group)
        || role(u, "student") && !Objects.equals(group, u.get("group_id")))
      throw ApiError.missing();
    s.get("groups", group);
  }

  @GetMapping("/gradebook")
  Object view(@RequestParam int subject_id, @RequestParam int group_id) {
    var u = s.user();
    scope(u, id(subject_id), id(group_id));
    var assessments =
        s.rows(
            "SELECT * FROM assessments WHERE subject_id=? AND group_id=? ORDER BY date,id",
            subject_id,
            group_id);
    var students =
        role(u, "student")
            ? List.of(u)
            : s.rows(
                "SELECT * FROM users WHERE role='student' AND group_id=? AND active=1 AND"
                    + " approved=1 ORDER BY full_name,id",
                group_id);
    var query =
        "SELECT g.assessment_id,g.student_id,g.value FROM grade_entries g JOIN assessments a ON"
            + " a.id=g.assessment_id JOIN users u ON g.student_id=u.id WHERE a.subject_id=? AND"
            + " a.group_id=? AND u.group_id=a.group_id AND u.active=1 AND u.approved=1 AND"
            + " u.role='student'";
    var order = " ORDER BY g.assessment_id,g.student_id";
    var entries =
        role(u, "student")
            ? s.rows(query + " AND u.id=?" + order, subject_id, group_id, u.get("id"))
            : s.rows(query + order, subject_id, group_id);
    var stats = new HashMap<Object, int[]>();
    for (var e : entries) {
      var st = stats.computeIfAbsent(e.get("student_id"), k -> new int[3]);
      var value = (String) e.get("value");
      if ("NP".equals(value)) st[2]++;
      else {
        st[0] += Integer.parseInt(value);
        st[1]++;
      }
    }
    var averages = new ArrayList<Map<String, Object>>();
    for (var student : students) {
      var id = student.get("id");
      var st = stats.getOrDefault(id, new int[3]);
      averages.add(
          fields(
              "student_id",
              id,
              "average",
              st[1] == 0 ? null : (double) st[0] / st[1],
              "graded_count",
              st[1],
              "np_count",
              st[2]));
    }
    return fields(
        "assessments",
        assessments,
        "students",
        students.stream().map(s::userJson).toList(),
        "entries",
        entries,
        "averages",
        averages);
  }

  @PostMapping("/assessments")
  Object create(@RequestBody Map<String, Object> b) {
    var u = s.staff();
    keys(b, "subject_id group_id title date week kind");
    int subject = id(b.get("subject_id")), group = id(b.get("group_id"));
    scope(u, subject, group);
    return s.get(
        "assessments",
        s.insert(
            "assessments",
            fields(
                "subject_id",
                subject,
                "group_id",
                group,
                "title",
                str(b, "title", 1, 400, true),
                "date",
                date(b.get("date")),
                "week",
                num(b.get("week"), 1, 15),
                "kind",
                str(b, "kind", 1, 30, true),
                "version",
                1)));
  }

  @PutMapping("/assessments/{id}/grades")
  Object save(@PathVariable int id, @RequestBody Map<String, Object> b) {
    var u = s.staff();
    var a = s.get("assessments", id);
    scope(u, a.get("subject_id"), a.get("group_id"));
    keys(b, "version entries");
    var version = id(b.get("version"));
    if (!(b.get("entries") instanceof List<?> entries) || entries.size() > 1000)
      throw ApiError.invalid();
    var edits = new LinkedHashMap<Integer, String>();
    var roster =
        new HashSet<>(
            s.db.queryForList(
                "SELECT id FROM users WHERE group_id=? AND role='student' AND approved=1 AND"
                    + " active=1",
                Integer.class,
                a.get("group_id")));
    for (var entry : entries) {
      if (!(entry instanceof Map<?, ?> e) || !e.keySet().equals(Set.of("student_id", "value")))
        throw ApiError.invalid();
      var student = id(e.get("student_id"));
      Object value = e.get("value");
      if (!roster.contains(student)
          || edits.containsKey(student)
          || value != null
              && (!(value instanceof String str) || !str.matches("NP|100|[1-9]?[0-9]")))
        throw ApiError.invalid();
      edits.put(student, (String) value);
    }
    if (s.db.update(
            "UPDATE assessments SET version=version+1 WHERE id=? AND version=?", id, version)
        != 1) throw new ApiError(409, "Журнал өзгерген. Оны жаңартып, қайта сақтаңыз.");
    edits.forEach(
        (student, value) -> {
          if (value == null)
            s.db.update(
                "DELETE FROM grade_entries WHERE assessment_id=? AND student_id=?", id, student);
          else
            s.db.update(
                "INSERT INTO grade_entries(assessment_id,student_id,value) VALUES(?,?,?) ON"
                    + " CONFLICT(assessment_id,student_id) DO UPDATE SET value=excluded.value",
                id,
                student,
                value);
        });
    return s.get("assessments", id);
  }

  @DeleteMapping("/assessments/{id}")
  Object remove(@PathVariable int id) {
    var u = s.staff();
    var a = s.get("assessments", id);
    scope(u, a.get("subject_id"), a.get("group_id"));
    s.db.update("DELETE FROM assessments WHERE id=?", id);
    return OK;
  }
}
