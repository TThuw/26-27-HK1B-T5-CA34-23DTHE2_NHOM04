package vn.edu.hutech.groupchat.client;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

public class LoginFrame extends JFrame {

    private final ClientController controller;

    private final JTextField txtHost =
            new JTextField("127.0.0.1");

    private final JTextField txtPort =
            new JTextField("5000");

    private final JTextField txtNickname =
            new JTextField();

    private final JButton btnConnect =
            ClientTheme.button("Kết nối", true);

    public LoginFrame(ClientController controller) {

        this.controller = controller;

        setTitle("Group Chat - Đăng nhập");

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        setResizable(false);

        JPanel mainPanel = ClientTheme.panel(new BorderLayout(), ClientTheme.WHITE);

        JPanel brand = ClientTheme.panel(new BorderLayout(), ClientTheme.NAVY);
        brand.setPreferredSize(new Dimension(245, 0));
        brand.setBorder(new EmptyBorder(32, 26, 32, 26));

        JPanel brandText = ClientTheme.panel(new GridLayout(0, 1, 0, 10), ClientTheme.NAVY);
        brandText.add(ClientTheme.label("GroupChat", 29, Font.BOLD, ClientTheme.WHITE));
        brandText.add(ClientTheme.label("Trò chuyện nhóm", 15, Font.PLAIN, new Color(0xBFCDE2)));
        brand.add(brandText, BorderLayout.NORTH);
        brand.add(ClientTheme.label("TCP  /  LOCAL & LAN", 12, Font.BOLD,
                new Color(0xBFCDE2)), BorderLayout.SOUTH);

        JPanel form = ClientTheme.panel(new BorderLayout(0, 18), ClientTheme.WHITE);
        form.setBorder(new EmptyBorder(28, 34, 28, 34));

        JPanel heading = ClientTheme.panel(new GridLayout(0, 1, 0, 6), ClientTheme.WHITE);
        heading.add(ClientTheme.label("Đăng nhập", 26, Font.BOLD, ClientTheme.TEXT));
        heading.add(ClientTheme.label("Nhập thông tin để kết nối máy chủ.", 13,
                Font.PLAIN, ClientTheme.MUTED));

        JPanel fields = ClientTheme.panel(null, ClientTheme.WHITE);
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        addField(fields, "Địa chỉ IP", txtHost);
        fields.add(Box.createVerticalStrut(12));
        addField(fields, "Cổng", txtPort);
        fields.add(Box.createVerticalStrut(12));
        addField(fields, "Nickname", txtNickname);

        JPanel inputPanel = ClientTheme.panel(new BorderLayout(), ClientTheme.WHITE);
        inputPanel.add(fields, BorderLayout.NORTH);
        form.add(heading, BorderLayout.NORTH);
        form.add(inputPanel, BorderLayout.CENTER);
        form.add(btnConnect, BorderLayout.SOUTH);

        mainPanel.add(brand, BorderLayout.WEST);
        mainPanel.add(form, BorderLayout.CENTER);
        setContentPane(mainPanel);

        btnConnect.addActionListener(e -> login());

        getRootPane().setDefaultButton(btnConnect);

        addWindowListener(new WindowAdapter() {

            @Override
            public void windowClosing(WindowEvent e) {

                controller.shutdown();
            }
        });

        setSize(690, 490);

        setLocationRelativeTo(null);
    }

    private void addField(JPanel target, String text, JTextField field) {
        JLabel label = ClientTheme.label(text, 13, Font.BOLD, ClientTheme.TEXT);
        label.setLabelFor(field);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        target.add(label);
        target.add(Box.createVerticalStrut(5));
        ClientTheme.field(field);
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, field.getPreferredSize().height));
        target.add(field);
    }

    private void login() {

        String host = txtHost.getText().trim();

        String nickname =
                txtNickname.getText().trim();

        if (host.isEmpty()) {

            showError("Vui lòng nhập địa chỉ IP");
            return;
        }

        int port;

        try {

            port = Integer.parseInt(
                    txtPort.getText().trim()
            );

            if (port < 1 || port > 65535) {

                showError("Cổng phải từ 1 đến 65535");
                return;
            }

        } catch (NumberFormatException e) {

            showError("Cổng không hợp lệ");
            return;
        }

        if (nickname.isEmpty()
                || nickname.length() > 24
                || nickname.chars()
                    .anyMatch(Character::isISOControl)) {

            showError(
                    "Nickname phải từ 1 đến 24 ký tự "
                    + "và không chứa ký tự điều khiển"
            );

            return;
        }

        controller.connectAndLogin(
                host, port, nickname
        );
    }

    public void setBusy(boolean busy) {

        txtHost.setEnabled(!busy);

        txtPort.setEnabled(!busy);

        txtNickname.setEnabled(!busy);

        btnConnect.setEnabled(!busy);

        btnConnect.setText(
                busy ? "Đang kết nối..." : "Kết nối"
        );
    }

    public void showError(String message) {

        JOptionPane.showMessageDialog(
                this,
                message,
                "Thông báo",
                JOptionPane.ERROR_MESSAGE
        );
    }
}