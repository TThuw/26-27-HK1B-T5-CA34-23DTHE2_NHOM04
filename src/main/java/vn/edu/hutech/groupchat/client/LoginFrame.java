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
            new JButton("Kết nối");

    public LoginFrame(ClientController controller) {

        this.controller = controller;

        setTitle("Group Chat - Đăng nhập");

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        setResizable(false);

        JPanel mainPanel = new JPanel(
                new BorderLayout(10, 15)
        );

        mainPanel.setBorder(
                new EmptyBorder(20, 25, 20, 25)
        );

        JLabel title = new JLabel(
                "GROUP CHAT",
                SwingConstants.CENTER
        );

        title.setFont(
                new Font("Dialog", Font.BOLD, 24)
        );

        mainPanel.add(title, BorderLayout.NORTH);

        JPanel formPanel = new JPanel(
                new GridLayout(3, 2, 10, 10)
        );

        formPanel.add(new JLabel("Địa chỉ IP:"));
        formPanel.add(txtHost);

        formPanel.add(new JLabel("Cổng:"));
        formPanel.add(txtPort);

        formPanel.add(new JLabel("Nickname:"));
        formPanel.add(txtNickname);

        mainPanel.add(formPanel, BorderLayout.CENTER);
        mainPanel.add(btnConnect, BorderLayout.SOUTH);

        setContentPane(mainPanel);

        btnConnect.addActionListener(e -> login());

        getRootPane().setDefaultButton(btnConnect);

        addWindowListener(new WindowAdapter() {

            @Override
            public void windowClosing(WindowEvent e) {

                controller.shutdown();
            }
        });

        setSize(440, 280);

        setLocationRelativeTo(null);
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