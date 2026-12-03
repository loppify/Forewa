package org.rostyslav.forewa.common.error;

public class FocusTransitionError extends RuntimeException {
    private final String code;

    public FocusTransitionError(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
