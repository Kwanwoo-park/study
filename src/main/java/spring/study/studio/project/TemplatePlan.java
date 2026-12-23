package spring.study.studio.project;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static spring.study.studio.Checks.require;
import static spring.study.studio.Checks.text;

/** Checkboxes outside fenced code become independent, unchecked tasks on import. */
record TemplatePlan(String notes, List<Step> steps) {
    record Step(String body, LocalDate due) {}
    private static final Pattern CHECK = Pattern.compile("^- \\[[ xX]]\\s+(.*)$");
    private static final Pattern DUE = Pattern.compile("\\s+@(\\+\\d{1,4}|\\d{4}-\\d{2}-\\d{2})$");

    static TemplatePlan read(String body, LocalDate start) {
        var notes = new ArrayList<String>();
        var tasks = new ArrayList<Step>();
        boolean code = false;
        for (var line : body.split("\\R", -1)) {
            if (line.stripLeading().startsWith("```")) code = !code;
            var check = CHECK.matcher(line.strip());
            if (code || !check.matches()) {
                notes.add(line);
                continue;
            }
            require(tasks.size() < 50, "템플릿당 할 일은 50개까지 만들 수 있어요.");
            var value = check.group(1);
            require(value.length() <= 267, "할 일은 마감일을 제외하고 255자까지 입력해 주세요.");
            var suffix = DUE.matcher(value);
            LocalDate due = null;
            if (suffix.find()) {
                var date = suffix.group(1);
                try {
                    due = date.startsWith("+") ? start.plusDays(Integer.parseInt(date.substring(1))) : LocalDate.parse(date);
                    require(due.getYear() >= 1000 && due.getYear() <= 9999, "마감일을 확인해 주세요.");
                } catch (DateTimeException e) {
                    require(false, "마감일을 확인해 주세요.");
                }
                value = value.substring(0, suffix.start());
            }
            tasks.add(new Step(text(value, 255), due));
        }
        return new TemplatePlan(String.join("\n", notes), List.copyOf(tasks));
    }
}
