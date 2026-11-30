package org.rostyslav.forewa.common.error;

public class FocusAlreadyActive extends RuntimeException {
    public FocusAlreadyActive(String message) {
        super(message);
    }
}
