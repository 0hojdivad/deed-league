package deedleague.friends;

import org.springframework.http.HttpStatus;

/** An expected refusal from the friends API: a status and an error code for the platform's error shape. */
public class FriendsProblem extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    FriendsProblem(HttpStatus status, String code) {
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

    static FriendsProblem gone() {
        return new FriendsProblem(HttpStatus.GONE, "invitation_gone");
    }
}
