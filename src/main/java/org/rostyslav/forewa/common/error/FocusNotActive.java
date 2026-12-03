package org.rostyslav.forewa.common.error;

public class FocusNotActive extends RuntimeException {
    public FocusNotActive() {
        super("Focus not active.");
    }
}
