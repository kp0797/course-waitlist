package com.example.waitlist.exception;

import java.util.List;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Returns every client error as RFC 9457 problem details with a stable, machine-readable code. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler
    ProblemDetail handleRejected(RequestRejectedException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(exception.reason().status(), exception.getMessage());
        problem.setProperty("code", exception.reason().name());
        return problem;
    }

    /** Covers malformed JSON, invalid learner ids, unsupported methods and similar framework errors. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception exception, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(exception, body, headers, status, request);
        if (status.is4xxClientError() && response != null && response.getBody() instanceof ProblemDetail problem) {
            problem.setProperty("code", "INVALID_REQUEST");
            explainInvalidLearnerId(exception, problem);
        }
        return response;
    }

    private static void explainInvalidLearnerId(Exception exception, ProblemDetail problem) {
        List<? extends MessageSourceResolvable> errors = switch (exception) {
            case MethodArgumentNotValidException invalidBody -> invalidBody.getFieldErrors();
            case HandlerMethodValidationException invalidPath -> invalidPath.getAllErrors();
            default -> List.of();
        };
        if (!errors.isEmpty()) {
            problem.setDetail("learnerId " + errors.getFirst().getDefaultMessage());
        }
    }
}
