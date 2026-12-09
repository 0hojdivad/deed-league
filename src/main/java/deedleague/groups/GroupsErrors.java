package deedleague.groups;

import deedleague.platform.ApiErrors;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Answers a groups refusal in the platform's error shape, wherever it is raised: the groups API, or
 * the friends component accepting a group link. Ordered before the platform's catch-all.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GroupsErrors {

    @ExceptionHandler(GroupsProblem.class)
    public ResponseEntity<Map<String, String>> problem(GroupsProblem p) {
        return ResponseEntity.status(p.status()).body(ApiErrors.body(p.code()));
    }
}
