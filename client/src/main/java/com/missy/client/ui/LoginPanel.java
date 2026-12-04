package com.missy.client.ui;

import com.missy.client.model.ClientModels.UserAccount;
import com.missy.client.service.MissyApiService;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.GridLayout;

public class LoginPanel extends JPanel {

    private final MissyApiService apiService;
    private final NavigationController nav;

    private final JTextField usernameField = new JTextField(20);
    private final JPasswordField passwordField = new JPasswordField(20);
    private final JCheckBox rememberBox = new JCheckBox("Remember me on this PC", true);
    private final JButton loginBtn = UiTheme.primaryButton("Sign In");
    private final JButton registerBtn = UiTheme.secondaryButton("Register Member");
    private final JLabel statusLabel = new JLabel(" ");

    public LoginPanel(MissyApiService apiService, NavigationController nav) {
        this.apiService = apiService;
        this.nav = nav;

        setBackground(UiTheme.BG);
        setLayout(new GridBagLayout());

        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(UiTheme.CARD_BG);
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UiTheme.BORDER, 1),
            BorderFactory.createEmptyBorder(28, 36, 28, 36)
        ));
        card.setPreferredSize(new Dimension(440, 440));

        JLabel title = new JLabel("MISSY TO-DO");
        title.setFont(UiTheme.font(Font.BOLD, 34f));
        title.setForeground(UiTheme.TEXT_PRIMARY);
        title.setAlignmentX(CENTER_ALIGNMENT);

        JLabel subtitle = new JLabel("Stage 2 Client-Server Edition  (" + apiService.getBaseUrl() + ")");
        subtitle.setFont(UiTheme.font(Font.PLAIN, 15f));
        subtitle.setForeground(UiTheme.TEXT_MUTED);
        subtitle.setAlignmentX(CENTER_ALIGNMENT);

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.setOpaque(false);
        form.setMaximumSize(new Dimension(360, 175));

        JLabel uLbl = new JLabel("Username:");
        uLbl.setFont(UiTheme.font(Font.BOLD, 16f));
        usernameField.setFont(UiTheme.font(Font.PLAIN, 16f));

        JLabel pLbl = new JLabel("Password:");
        pLbl.setFont(UiTheme.font(Font.BOLD, 16f));
        passwordField.setFont(UiTheme.font(Font.PLAIN, 16f));

        rememberBox.setOpaque(false);
        rememberBox.setFont(UiTheme.font(Font.PLAIN, 14f));
        rememberBox.setForeground(UiTheme.TEXT_PRIMARY);

        form.add(uLbl);
        form.add(usernameField);
        form.add(pLbl);
        form.add(passwordField);
        form.add(rememberBox);

        JPanel buttons = new JPanel(new GridLayout(1, 2, 10, 0));
        buttons.setOpaque(false);
        buttons.setMaximumSize(new Dimension(360, 40));
        buttons.add(loginBtn);
        buttons.add(registerBtn);

        JLabel demoHint = new JLabel("Demo -> MEMBER: member / member123   |   ADMIN: admin / admin123");
        demoHint.setFont(UiTheme.font(Font.PLAIN, 13f));
        demoHint.setForeground(UiTheme.TEXT_MUTED);
        demoHint.setAlignmentX(CENTER_ALIGNMENT);

        statusLabel.setFont(UiTheme.font(Font.PLAIN, 14f));
        statusLabel.setForeground(UiTheme.DANGER);
        statusLabel.setAlignmentX(CENTER_ALIGNMENT);

        card.add(title);
        card.add(Box.createVerticalStrut(4));
        card.add(subtitle);
        card.add(Box.createVerticalStrut(22));
        card.add(form);
        card.add(Box.createVerticalStrut(18));
        card.add(buttons);
        card.add(Box.createVerticalStrut(16));
        card.add(demoHint);
        card.add(Box.createVerticalStrut(10));
        card.add(statusLabel);

        add(card);

        loginBtn.addActionListener(e -> doLogin());
        passwordField.addActionListener(e -> doLogin());
        registerBtn.addActionListener(e -> openRegisterDialog());
    }

    private void doLogin() {
        String username = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());

        if (username.isBlank() || password.isBlank()) {
            statusLabel.setForeground(UiTheme.DANGER);
            statusLabel.setText("Enter username and password.");
            return;
        }

        setBusy(true, "Signing in...");
        boolean remember = rememberBox.isSelected();
        UiTheme.runAsync(
            () -> apiService.login(username, password, remember),
            user -> {
                setBusy(false, " ");
                passwordField.setText("");
                if ("ADMIN".equalsIgnoreCase(user.roleName())) {
                    nav.resetTo(States.ADMIN);
                } else {
                    nav.resetTo(States.MAIN);
                }
            },
            err -> {
                setBusy(false, err.getMessage());
                statusLabel.setForeground(UiTheme.DANGER);
            }
        );
    }

    private void openRegisterDialog() {
        JTextField uField = new JTextField();
        JTextField eField = new JTextField();
        JPasswordField pField = new JPasswordField();

        JPanel form = new JPanel(new GridLayout(0, 1, 6, 6));
        form.add(new JLabel("Username (min 3 chars):"));
        form.add(uField);
        form.add(new JLabel("Email:"));
        form.add(eField);
        form.add(new JLabel("Password (min 6 chars):"));
        form.add(pField);

        int res = JOptionPane.showConfirmDialog(
            this, form, "Register New Member Account",
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE
        );
        if (res != JOptionPane.OK_OPTION) {
            return;
        }

        String u = uField.getText().trim();
        String em = eField.getText().trim();
        String pw = new String(pField.getPassword());

        setBusy(true, "Creating account...");
        UiTheme.runAsync(
            () -> apiService.register(u, em, pw),
            (UserAccount created) -> {
                setBusy(false, "Account '" + created.username() + "' created! You can sign in now.");
                statusLabel.setForeground(UiTheme.SUCCESS);
                usernameField.setText(created.username());
                passwordField.setText("");
            },
            err -> {
                setBusy(false, err.getMessage());
                statusLabel.setForeground(UiTheme.DANGER);
            }
        );
    }

    public void attemptAutoLogin() {
        setBusy(true, "Restoring saved session...");
        UiTheme.runAsync(
            apiService::tryRestoreSession,
            user -> {
                setBusy(false, " ");
                if (user != null) {
                    nav.resetTo("ADMIN".equalsIgnoreCase(user.roleName()) ? States.ADMIN : States.MAIN);
                }
            },
            err -> setBusy(false, " ")
        );
    }

    private void setBusy(boolean busy, String message) {
        loginBtn.setEnabled(!busy);
        registerBtn.setEnabled(!busy);
        statusLabel.setForeground(UiTheme.TEXT_MUTED);
        statusLabel.setText(message);
    }
}
