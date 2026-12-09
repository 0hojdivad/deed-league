package deedleague.deeds;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Checks a new deed's fields, in the order the specs name them: with, description, points,
 * happenedOn, inviteeName. Design: docs/intent/deeds/deeds-design.md § A deed
 */
// @spec DEED-REC-003, DEED-REC-004, DEED-REC-005, DEED-REC-006, DEED-REC-008, DEED-INV-001
record DeedInput(Long friendId, String inviteeName, boolean iDidIt, String description, int points, LocalDate happenedOn) {

    static final int DESCRIPTION_MAX = 140;
    static final int NAME_MAX = 60;

    private static final Pattern DAY = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final DateTimeFormatter STRICT_DAY = DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    static DeedInput parse(Map<String, Object> body) {
        if (body == null) {
            throw DeedsProblem.invalid("with");
        }
        boolean hasFriend = body.get("friendId") != null;
        boolean hasInvitee = body.get("inviteeName") != null;
        if (hasFriend == hasInvitee) {
            throw DeedsProblem.invalid("with");
        }
        String description = text(body.get("description"), DESCRIPTION_MAX, "description");
        int points = points(body.get("points"));
        LocalDate day = day(body.get("happenedOn"));
        String invitee = hasInvitee ? text(body.get("inviteeName"), NAME_MAX, "inviteeName") : null;
        Long friend = hasFriend ? friendId(body.get("friendId")) : null;
        return new DeedInput(friend, invitee, Boolean.TRUE.equals(body.get("iDidIt")), description, points, day);
    }

    /** One line of plain text, trimmed, of 1 to {@code max} characters (code points). */
    static String text(Object value, int max, String field) {
        if (!(value instanceof String s)) {
            throw DeedsProblem.invalid(field);
        }
        String trimmed = s.strip();
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > max || trimmed.codePoints().anyMatch(DeedInput::isControl)) {
            throw DeedsProblem.invalid(field);
        }
        return trimmed;
    }

    private static boolean isControl(int cp) {
        int type = Character.getType(cp);
        return Character.isISOControl(cp) || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
    }

    /** A JSON integer from 1 to 100; strings, fractions, decimals such as 30.0 and null are refused. */
    static int points(Object value) {
        if ((value instanceof Integer || value instanceof Long) && ((Number) value).longValue() >= 1 && ((Number) value).longValue() <= 100) {
            return ((Number) value).intValue();
        }
        throw DeedsProblem.invalid("points");
    }

    /** A real date written YYYY-MM-DD, from 31 days before the UTC date to 1 day after it. */
    static LocalDate day(Object value) {
        if (!(value instanceof String s) || !DAY.matcher(s).matches()) {
            throw DeedsProblem.invalid("happenedOn");
        }
        LocalDate day;
        try {
            day = LocalDate.parse(s, STRICT_DAY);
        } catch (DateTimeParseException e) {
            throw DeedsProblem.invalid("happenedOn");
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (day.isBefore(today.minusDays(31)) || day.isAfter(today.plusDays(1))) {
            throw DeedsProblem.invalid("happenedOn");
        }
        return day;
    }

    private static Long friendId(Object value) {
        return value instanceof Integer || value instanceof Long ? ((Number) value).longValue() : -1L;
    }
}
