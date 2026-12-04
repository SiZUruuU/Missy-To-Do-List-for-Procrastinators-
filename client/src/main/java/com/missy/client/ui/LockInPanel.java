package com.missy.client.ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagLayout;

/**
 * Pure UI-only Lock-In focus mode (no database table required per project design).
 */
public class LockInPanel extends JPanel {

    private int remainingSeconds = 25 * 60;
    private final JLabel timerLabel = new JLabel("25:00");
    private final JLabel stateLabel = new JLabel("Distraction-free focus mode (UI-only)");
    private final Timer swingTimer;

    public LockInPanel(NavigationController nav) {
        setBackground(UiTheme.BG);
        setLayout(new BorderLayout(12, 12));
        setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        top.setOpaque(false);
        JButton backBtn = UiTheme.secondaryButton("< Back");
        backBtn.addActionListener(e -> {
            stopTimer();
            nav.goBack();
        });
        JLabel title = new JLabel("Lock-In Mode");
        title.setFont(UiTheme.font(Font.BOLD, 28f));
        title.setForeground(UiTheme.TEXT_PRIMARY);
        top.add(backBtn);
        top.add(title);
        add(top, BorderLayout.NORTH);

        JPanel centerWrap = new JPanel(new GridBagLayout());
        centerWrap.setOpaque(false);

        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(UiTheme.CARD_BG);
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UiTheme.BORDER, 1),
            BorderFactory.createEmptyBorder(30, 48, 30, 48)
        ));
        card.setPreferredSize(new Dimension(460, 310));

        timerLabel.setFont(UiTheme.font(Font.BOLD, 72f));
        timerLabel.setForeground(UiTheme.ACCENT);
        timerLabel.setAlignmentX(CENTER_ALIGNMENT);

        stateLabel.setFont(UiTheme.font(Font.PLAIN, 17f));
        stateLabel.setForeground(UiTheme.TEXT_MUTED);
        stateLabel.setAlignmentX(CENTER_ALIGNMENT);

        JPanel presets = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
        presets.setOpaque(false);
        JButton m10 = UiTheme.secondaryButton("10 min");
        JButton m25 = UiTheme.secondaryButton("25 min");
        JButton m50 = UiTheme.secondaryButton("50 min");
        m10.addActionListener(e -> setMinutes(10));
        m25.addActionListener(e -> setMinutes(25));
        m50.addActionListener(e -> setMinutes(50));
        presets.add(m10);
        presets.add(m25);
        presets.add(m50);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        controls.setOpaque(false);
        JButton startBtn = UiTheme.successButton("Start Focus");
        JButton pauseBtn = UiTheme.secondaryButton("Pause");
        JButton resetBtn = UiTheme.dangerButton("Reset");

        swingTimer = new Timer(1000, e -> {
            if (remainingSeconds > 0) {
                remainingSeconds--;
                updateTimerDisplay();
            } else {
                stopTimer();
                stateLabel.setText("Session complete! Go claim your task points!");
            }
        });

        startBtn.addActionListener(e -> {
            if (!swingTimer.isRunning()) {
                swingTimer.start();
                stateLabel.setText("Locked in — stay off distractions!");
            }
        });
        pauseBtn.addActionListener(e -> {
            stopTimer();
            stateLabel.setText("Paused");
        });
        resetBtn.addActionListener(e -> setMinutes(25));

        controls.add(startBtn);
        controls.add(pauseBtn);
        controls.add(resetBtn);

        card.add(timerLabel);
        card.add(Box.createVerticalStrut(8));
        card.add(stateLabel);
        card.add(Box.createVerticalStrut(20));
        card.add(presets);
        card.add(Box.createVerticalStrut(14));
        card.add(controls);

        centerWrap.add(card);
        add(centerWrap, BorderLayout.CENTER);
    }

    private void setMinutes(int mins) {
        stopTimer();
        remainingSeconds = mins * 60;
        updateTimerDisplay();
        stateLabel.setText("Ready for " + mins + "-minute Lock-In");
    }

    private void stopTimer() {
        if (swingTimer.isRunning()) {
            swingTimer.stop();
        }
    }

    private void updateTimerDisplay() {
        int mins = remainingSeconds / 60;
        int secs = remainingSeconds % 60;
        timerLabel.setText(String.format("%02d:%02d", mins, secs));
    }
}
