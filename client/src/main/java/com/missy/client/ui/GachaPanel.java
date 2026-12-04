package com.missy.client.ui;

import com.missy.client.event.ClientEvents.GachaPulledEvent;
import com.missy.client.event.ClientEvents.ScreenChangedEvent;
import com.missy.client.event.EventBus;
import com.missy.client.model.ClientModels.GachaBanner;
import com.missy.client.model.ClientModels.ProfileSummary;
import com.missy.client.model.ClientModels.UserCosmetic;
import com.missy.client.service.MissyApiService;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.List;

public class GachaPanel extends JPanel {

    private final MissyApiService apiService;
    private final EventBus eventBus;
    private final NavigationController nav;

    private final JLabel balanceLabel = new JLabel("Balance: -- pts");
    private final JLabel statusLabel = new JLabel("Select a banner and pull a capsule!");
    private final DefaultListModel<GachaBanner> bannerModel = new DefaultListModel<>();
    private final JList<GachaBanner> bannerList = new JList<>(bannerModel);
    private final DefaultListModel<String> inventoryModel = new DefaultListModel<>();
    private final JList<String> inventoryList = new JList<>(inventoryModel);

    public GachaPanel(MissyApiService apiService, EventBus eventBus, NavigationController nav) {
        this.apiService = apiService;
        this.eventBus = eventBus;
        this.nav = nav;

        setBackground(UiTheme.BG);
        setLayout(new BorderLayout(12, 12));
        setBorder(BorderFactory.createEmptyBorder(18, 22, 14, 22));

        // Top bar
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);
        JButton backBtn = UiTheme.secondaryButton("< Back");
        backBtn.addActionListener(e -> nav.goBack());
        JLabel title = new JLabel("Missy Gacha Capsules");
        title.setFont(UiTheme.font(Font.BOLD, 28f));
        title.setForeground(UiTheme.TEXT_PRIMARY);
        left.add(backBtn);
        left.add(title);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        balanceLabel.setFont(UiTheme.font(Font.BOLD, 18f));
        balanceLabel.setForeground(UiTheme.ACCENT);
        JButton refreshBtn = UiTheme.secondaryButton("Refresh");
        refreshBtn.addActionListener(e -> reloadGacha("Refreshed gacha banners & inventory"));
        right.add(balanceLabel);
        right.add(refreshBtn);

        top.add(left, BorderLayout.WEST);
        top.add(right, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        // Center split: Left = Banners, Right = Owned Inventory
        JPanel leftCard = new JPanel(new BorderLayout(8, 8));
        leftCard.setBackground(UiTheme.CARD_BG);
        leftCard.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UiTheme.BORDER, 1),
            BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));
        JLabel bTitle = new JLabel("Active Limited-Stock Banners");
        bTitle.setFont(UiTheme.font(Font.BOLD, 18f));
        bannerList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        bannerList.setFont(UiTheme.font(Font.PLAIN, 16f));
        bannerList.setCellRenderer((list, banner, idx, sel, focus) -> {
            JLabel lbl = new JLabel(String.format(
                "  #%d  %s   |   Cost: %d pts   |   Stock Left: %d   (%d items)",
                banner.bannerId(), banner.name(), banner.pullCost(), banner.remainingPulls(),
                banner.cosmetics() == null ? 0 : banner.cosmetics().size()
            ));
            lbl.setOpaque(true);
            lbl.setFont(UiTheme.font(Font.BOLD, 15f));
            lbl.setBorder(BorderFactory.createEmptyBorder(10, 8, 10, 8));
            lbl.setBackground(sel ? UiTheme.ACCENT_SOFT : UiTheme.CARD_BG);
            lbl.setForeground(banner.remainingPulls() == 0 ? UiTheme.DANGER : UiTheme.TEXT_PRIMARY);
            return lbl;
        });

        JButton pullBtn = UiTheme.primaryButton("Pull 1 Capsule (Transaction B)");
        pullBtn.addActionListener(e -> pullSelectedBanner());

        leftCard.add(bTitle, BorderLayout.NORTH);
        leftCard.add(new JScrollPane(bannerList), BorderLayout.CENTER);
        leftCard.add(pullBtn, BorderLayout.SOUTH);

        JPanel rightCard = new JPanel(new BorderLayout(8, 8));
        rightCard.setBackground(UiTheme.CARD_BG);
        rightCard.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UiTheme.BORDER, 1),
            BorderFactory.createEmptyBorder(12, 12, 12, 12)
        ));
        JLabel iTitle = new JLabel("Your Owned Cosmetics");
        iTitle.setFont(UiTheme.font(Font.BOLD, 18f));
        inventoryList.setFont(UiTheme.font(Font.PLAIN, 15f));
        rightCard.add(iTitle, BorderLayout.NORTH);
        rightCard.add(new JScrollPane(inventoryList), BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCard, rightCard);
        split.setResizeWeight(0.58);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);

        statusLabel.setFont(UiTheme.font(Font.PLAIN, 15f));
        statusLabel.setForeground(UiTheme.TEXT_MUTED);
        add(statusLabel, BorderLayout.SOUTH);

        eventBus.subscribe(GachaPulledEvent.class, e -> reloadGacha("Won '" + e.cosmeticName() + "' (" + e.rarity() + ")!"));
        eventBus.subscribe(ScreenChangedEvent.class, e -> {
            if (e.current() == States.GACHA) {
                reloadGacha("Loaded live gacha banners via HTTP");
            }
        });
    }

    private void reloadGacha(String message) {
        statusLabel.setText(message);
        UiTheme.runAsync(
            () -> new Object[] { apiService.fetchProfile(), apiService.fetchBanners(), apiService.fetchInventory() },
            data -> {
                ProfileSummary profile = (ProfileSummary) data[0];
                @SuppressWarnings("unchecked")
                List<GachaBanner> banners = (List<GachaBanner>) data[1];
                @SuppressWarnings("unchecked")
                List<UserCosmetic> inventory = (List<UserCosmetic>) data[2];

                balanceLabel.setText("Balance: " + profile.pointBalance() + " pts");

                bannerModel.clear();
                for (GachaBanner b : banners) {
                    bannerModel.addElement(b);
                }
                if (!bannerModel.isEmpty() && bannerList.getSelectedIndex() < 0) {
                    bannerList.setSelectedIndex(0);
                }

                inventoryModel.clear();
                if (inventory.isEmpty()) {
                    inventoryModel.addElement("  (No cosmetics yet — pull a capsule!)");
                } else {
                    for (UserCosmetic c : inventory) {
                        inventoryModel.addElement(String.format(
                            "  [%s] %s (%s)  x%d",
                            c.rarity(), c.name(), c.category(), c.quantity()
                        ));
                    }
                }
            },
            err -> {
                statusLabel.setText("Error: " + err.getMessage());
                UiTheme.showError(this, "Gacha Load Error", err);
            }
        );
    }

    private void pullSelectedBanner() {
        GachaBanner selected = bannerList.getSelectedValue();
        if (selected == null) {
            JOptionPane.showMessageDialog(this, "Select a gacha banner first.", "No Banner Selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        statusLabel.setText("Pulling capsule from '" + selected.name() + "' (row-locked transaction)...");
        UiTheme.runAsync(
            () -> apiService.pullFromBanner(selected.bannerId()),
            res -> JOptionPane.showMessageDialog(
                this,
                "You pulled: " + res.wonCosmetic().name() + "\n"
                    + "Rarity: " + res.wonCosmetic().rarity() + " (" + res.wonCosmetic().category() + ")\n"
                    + "Spent: -" + res.pointsSpent() + " pts\n"
                    + "New Balance: " + res.newPointBalance() + " pts\n"
                    + "Banner Stock Left: " + res.remainingBannerPulls(),
                "Gacha Pull Result!",
                JOptionPane.INFORMATION_MESSAGE
            ),
            err -> {
                statusLabel.setText("Pull rejected: " + err.getMessage());
                UiTheme.showError(this, "Gacha Pull Rejected", err);
            }
        );
    }
}
