package com.rdfplatform.shared;

import jakarta.validation.ConstraintViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;
import java.time.Instant;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(PlatformException.class)
    ProblemDetail handlePlatformException(PlatformException exception) {
        var detail = ProblemDetail.forStatusAndDetail(
                HttpStatusCode.valueOf(exception.status()),
                exception.getMessage()
        );
        detail.setTitle(exception.code());
        detail.setType(URI.create("urn:rdf-platform:error:" + exception.code().toLowerCase()));
        detail.setProperty("timestamp", Instant.now());
        return detail;
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, ConstraintViolationException.class})
    ProblemDetail handleValidation(Exception exception) {
        var detail = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                exception.getMessage()
        );
        detail.setTitle("VALIDATION_FAILED");
        detail.setProperty("timestamp", Instant.now());
        return detail;
    }
}
