package deedleague.deeds;

import org.springframework.http.HttpStatus;

/** An expected refusal from the deeds API: a status, an error code and, for invalid input, the field. */
public class DeedsProblem extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final String field;

    DeedsProblem(HttpStatus status, String code, String field) {
        super(code, null, false, false);
        this.status = status;
        this.code = code;
        this.field = field;
    }

    static DeedsProblem invalid(String field) {
        return new DeedsProblem(HttpStatus.BAD_REQUEST, "invalid_deed", field);
    }

    static DeedsProblem changed() {
        return new DeedsProblem(HttpStatus.CONFLICT, "deed_changed", null);
    }

    static DeedsProblem noSuchDeed() {
        return new DeedsProblem(HttpStatus.NOT_FOUND, "no_such_deed", null);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public String field() {
        return field;
    }
}
