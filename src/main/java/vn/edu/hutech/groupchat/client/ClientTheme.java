package vn.edu.hutech.groupchat.client;

import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Local styling for AT login and lobby only. No global LookAndFeel changes. */
final class ClientTheme {
    static final Color BACKGROUND = new Color(0xF0F3F9);
    static final Color WHITE = Color.WHITE;
    static final Color NAVY = new Color(0x17283F);
    static final Color TEXT = new Color(0x17283F);
    static final Color MUTED = new Color(0x54647A);
    static final Color PRIMARY = new Color(0x5352CE);
    static final Color PRIMARY_HOVER = new Color(0x4443B7);
    static final Color BORDER = new Color(0xD9E0EB);
    static final Color SELECTED = new Color(0xE9E9FC);

    private ClientTheme() {}

    static Font font(int size, int weight) {
        return new Font("Dialog", weight, size);
    }

    static JLabel label(String text, int size, int weight, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(font(size, weight));
        label.setForeground(color);
        return label;
    }

    static JPanel panel(LayoutManager layout, Color color) {
        JPanel panel = new JPanel(layout);
        panel.setBackground(color);
        return panel;
    }

    static void field(JTextField field) {
        field.setFont(font(14, Font.PLAIN));
        field.setForeground(TEXT);
        field.setCaretColor(PRIMARY);
        field.setBackground(WHITE);
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER),
                new EmptyBorder(10, 12, 10, 12)));
    }

    static JButton button(String text, boolean primary) {
        return new JButton(text) {
            {
                setFont(font(13, Font.BOLD));
                setMargin(new Insets(10, 18, 10, 18));
                setBorder(new EmptyBorder(10, 18, 10, 18));
                setContentAreaFilled(false);
                setOpaque(false);
                setFocusPainted(false);
                setRolloverEnabled(true);
                setForeground(primary ? WHITE : NAVY);
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            }
            @Override
            protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                ButtonModel model = getModel();
                Color fill = !isEnabled() ? new Color(0xE0E5ED)
                        : primary ? (model.isRollover() || model.isPressed() ? PRIMARY_HOVER : PRIMARY)
                        : (model.isRollover() || model.isPressed() ? SELECTED : WHITE);
                g.setColor(fill);
                g.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
                if (!primary || hasFocus()) {
                    g.setColor(hasFocus() ? new Color(0x8686F0) : BORDER);
                    g.setStroke(new BasicStroke(hasFocus() ? 2f : 1f));
                    g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 14, 14);
                }
                g.dispose();
                super.paintComponent(graphics);
            }
        };
    }
}
