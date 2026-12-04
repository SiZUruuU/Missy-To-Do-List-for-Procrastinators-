package com.missy.client.ui;

import com.missy.client.event.ClientEvents.ScreenChangedEvent;
import com.missy.client.event.EventBus;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.CardLayout;
import java.util.Objects;

public class NavigationController {

    private final ScreenManager screenManager;
    private final CardLayout cardLayout;
    private final JPanel container;
    private final EventBus eventBus;

    public NavigationController(
        ScreenManager screenManager,
        CardLayout cardLayout,
        JPanel container,
        EventBus eventBus
    ) {
        this.screenManager = Objects.requireNonNull(screenManager);
        this.cardLayout = Objects.requireNonNull(cardLayout);
        this.container = Objects.requireNonNull(container);
        this.eventBus = Objects.requireNonNull(eventBus);
    }

    public void navigateTo(States next) {
        Objects.requireNonNull(next);
        requireEdt();
        States previous = screenManager.current();
        if (screenManager.push(next)) {
            showScreen(previous);
        }
    }

    public void goBack() {
        requireEdt();
        States previous = screenManager.current();
        if (screenManager.pop()) {
            showScreen(previous);
        }
    }

    public void resetTo(States target) {
        Objects.requireNonNull(target);
        requireEdt();
        States previous = screenManager.current();
        screenManager.reset(target);
        showScreen(previous);
    }

    private void showScreen(States previous) {
        States current = screenManager.current();
        cardLayout.show(container, current.name());
        eventBus.publish(new ScreenChangedEvent(previous, current));
    }

    private void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Navigation must run on the Swing EDT");
        }
    }
}
