package com.missy.client.ui;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

public class ScreenManager {

    private final Deque<States> stack = new ArrayDeque<>();

    public ScreenManager(States initial) {
        stack.push(Objects.requireNonNull(initial, "Initial state cannot be null"));
    }

    public States current() {
        return stack.peek();
    }

    public boolean push(States next) {
        Objects.requireNonNull(next);
        if (current() == next) {
            return false;
        }
        stack.push(next);
        return true;
    }

    public boolean pop() {
        if (stack.size() <= 1) {
            return false;
        }
        stack.pop();
        return true;
    }

    public void reset(States screen) {
        Objects.requireNonNull(screen);
        stack.clear();
        stack.push(screen);
    }
}
