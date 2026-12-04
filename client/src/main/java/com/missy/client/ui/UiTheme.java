package com.missy.client.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.SwingWorker;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Font;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

public final class UiTheme {

    public static final Color BG = Color.decode("#f2f1f3");
    public static final Color CARD_BG = Color.WHITE;
    public static final Color BORDER = Color.decode("#d8d5de");
    public static final Color ACCENT = Color.decode("#5e60ce");
    public static final Color ACCENT_SOFT = Color.decode("#ede9fe");
    public static final Color DANGER = Color.decode("#c1121f");
    public static final Color SUCCESS = Color.decode("#2a9d8f");
    public static final Color WARNING = Color.decode("#d99b16");
    public static final Color TEXT_PRIMARY = Color.decode("#22223b");
    public static final Color TEXT_MUTED = Color.decode("#6c6a7c");

    private static final Font BASE_FONT = loadBaseFont();

    private UiTheme() {}

    private static Font loadBaseFont() {
        try (InputStream in = UiTheme.class.getResourceAsStream("/Assets/Fonts/x12y16pxMaruMonica.ttf")) {
            if (in != null) {
                return Font.createFont(Font.TRUETYPE_FONT, in);
            }
        } catch (Exception ignored) {
        }
        try {
            Path fallback = Path.of("src", "Assets", "Fonts", "x12y16pxMaruMonica.ttf");
            if (Files.exists(fallback)) {
                return Font.createFont(Font.TRUETYPE_FONT, fallback.toFile());
            }
        } catch (Exception ignored) {
        }
        return new Font("SansSerif", Font.PLAIN, 15);
    }

    public static Font font(int style, float size) {
        return BASE_FONT.deriveFont(style, size);
    }

    public static JButton primaryButton(String text) {
        return styledButton(text, ACCENT, Color.WHITE);
    }

    public static JButton successButton(String text) {
        return styledButton(text, SUCCESS, Color.WHITE);
    }

    public static JButton dangerButton(String text) {
        return styledButton(text, DANGER, Color.WHITE);
    }

    public static JButton secondaryButton(String text) {
        JButton btn = styledButton(text, Color.WHITE, TEXT_PRIMARY);
        btn.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(BORDER, 1),
            BorderFactory.createEmptyBorder(7, 14, 7, 14)
        ));
        return btn;
    }

    private static JButton styledButton(String text, Color bg, Color fg) {
        JButton btn = new JButton(text);
        btn.setFont(font(Font.BOLD, 16f));
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFocusPainted(false);
        btn.setOpaque(true);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setBorder(BorderFactory.createEmptyBorder(8, 15, 8, 15));
        return btn;
    }

    /**
     * Runs HTTP/network work off the Swing EDT inside a SwingWorker,
     * then invokes callbacks safely on the EDT.
     */
    public static <T> void runAsync(
        Callable<T> backgroundTask,
        Consumer<T> onSuccess,
        Consumer<Throwable> onError
    ) {
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return backgroundTask.call();
            }

            @Override
            protected void done() {
                try {
                    T result = get();
                    if (onSuccess != null) {
                        onSuccess.accept(result);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    if (onError != null) {
                        onError.accept(e);
                    }
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (onError != null) {
                        onError.accept(cause);
                    }
                }
            }
        }.execute();
    }

    public static void showError(Component parent, String title, Throwable err) {
        String msg = (err != null && err.getMessage() != null) ? err.getMessage() : String.valueOf(err);
        JOptionPane.showMessageDialog(parent, msg, title, JOptionPane.ERROR_MESSAGE);
    }
}
