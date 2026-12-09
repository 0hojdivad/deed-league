package deedleague.groups;

import org.springframework.http.HttpStatus;

/** An expected refusal from the groups API: a status and an error code for the platform's error shape. */
public class GroupsProblem extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    GroupsProblem(HttpStatus status, String code) {
        super(code, null, false, false);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    static GroupsProblem notFound(String code) {
        return new GroupsProblem(HttpStatus.NOT_FOUND, code);
    }

    static GroupsProblem conflict(String code) {
        return new GroupsProblem(HttpStatus.CONFLICT, code);
    }

    static GroupsProblem noSuchGroup() {
        return notFound("no_such_group");
    }

    static GroupsProblem notOwner() {
        return new GroupsProblem(HttpStatus.FORBIDDEN, "not_owner");
    }

    static GroupsProblem spouseGroup() {
        return conflict("spouse_group");
    }
}
