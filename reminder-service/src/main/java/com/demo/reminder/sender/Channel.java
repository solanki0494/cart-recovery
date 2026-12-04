package com.demo.reminder.sender;

public enum Channel {
    EMAIL, PUSH;

    /** The experiment variant can pick the channel ("push"); everything else goes by email. */
    public static Channel forVariant(String variant) {
        return "push".equalsIgnoreCase(variant) ? PUSH : EMAIL;
    }
}
