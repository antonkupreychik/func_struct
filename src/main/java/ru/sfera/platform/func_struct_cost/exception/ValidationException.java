package ru.sfera.platform.func_struct_cost.exception;

import lombok.Getter;

@Getter
public class ValidationException extends RuntimeException {
    private final String header;

    public ValidationException(String header, String message) {
        super(message);
        this.header = header;
    }
}