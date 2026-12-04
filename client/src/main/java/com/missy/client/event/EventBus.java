package com.missy.client.event;

import javax.swing.SwingUtilities;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;


public class EventBus {

    private final ConcurrentHashMap<Class<? extends AppEvent>,
            CopyOnWriteArrayList<Consumer<? extends AppEvent>>> listeners = new ConcurrentHashMap<>();

    public <T extends AppEvent> void subscribe(Class<T> type, Consumer<T> listener) {
        Objects.requireNonNull(type, "Event type cannot be null");
        Objects.requireNonNull(listener, "Listener cannot be null");
        listeners.computeIfAbsent(type, ignored -> new CopyOnWriteArrayList<>()).add(listener);
    }

    public <T extends AppEvent> void unsubscribe(Class<T> type, Consumer<T> listener) {
        Objects.requireNonNull(type, "Event type cannot be null");
        Objects.requireNonNull(listener, "Listener cannot be null");

        CopyOnWriteArrayList<Consumer<? extends AppEvent>> subscribers = listeners.get(type);
        if (subscribers == null) {
            return;
        }
        subscribers.remove(listener);
        if (subscribers.isEmpty()) {
            listeners.remove(type, subscribers);
        }
    }

    @SuppressWarnings("unchecked")
    public <T extends AppEvent> void publish(T event) {
        Objects.requireNonNull(event, "Event cannot be null");

        CopyOnWriteArrayList<Consumer<? extends AppEvent>> subscribers = listeners.get(event.getClass());
        if (subscribers == null) {
            return;
        }

        for (Consumer<? extends AppEvent> subscriber : subscribers) {
            try {
                ((Consumer<T>) subscriber).accept(event);
            } catch (RuntimeException error) {
                System.err.println("Listener failed for " + event.getClass().getSimpleName());
                error.printStackTrace();
            }
        }
    }

    public <T extends AppEvent> void publishOnEdt(T event) {
        Objects.requireNonNull(event, "Event cannot be null");
        if (SwingUtilities.isEventDispatchThread()) {
            publish(event);
        } else {
            SwingUtilities.invokeLater(() -> publish(event));
        }
    }
}
