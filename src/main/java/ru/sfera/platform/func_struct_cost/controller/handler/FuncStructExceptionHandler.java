package ru.sfera.platform.func_struct_cost.controller.handler;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ru.sfera.platform.func_struct_cost.exception.ValidationException;

import java.util.Map;

@RestControllerAdvice
public class FuncStructExceptionHandler {

    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<Map<String, String>> handleValidation(ValidationException ex) {
        return ResponseEntity.badRequest().body(Map.of(
            "header", ex.getHeader(),
            "message", ex.getMessage()
        ));
    }
}