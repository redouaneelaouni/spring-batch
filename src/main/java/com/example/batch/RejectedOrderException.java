package com.example.batch;

/** Rejet métier : skippable. Porte la ligne source et un code de motif exploitable. */
public class RejectedOrderException extends RuntimeException {
    private final String code;
    private final OrderInput input;

    public RejectedOrderException(String code, String message, OrderInput input) {
        super(message);
        this.code = code;
        this.input = input;
    }
    public String code() { return code; }
    public OrderInput input() { return input; }
}
