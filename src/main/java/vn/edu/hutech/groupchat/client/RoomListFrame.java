package vn.edu.hutech.groupchat.client;

import vn.edu.hutech.groupchat.common.RoomInfo;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;

public class RoomListFrame extends JFrame {

    public RoomListFrame(
            ClientController controller,
            String nickname
    ) {

        setTitle("Group Chat - Lobby");

        setSize(450, 300);

        setLocationRelativeTo(null);

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        JLabel lblWelcome = new JLabel(
                "Xin chào, " + nickname,
                SwingConstants.CENTER
        );

        JLabel lblStatus = new JLabel(
                "Đăng nhập thành công",
                SwingConstants.CENTER
        );

        JButton btnLogout = new JButton("Đăng xuất");

        setLayout(new BorderLayout(10, 10));

        add(lblWelcome, BorderLayout.NORTH);

        add(lblStatus, BorderLayout.CENTER);

        add(btnLogout, BorderLayout.SOUTH);

        btnLogout.addActionListener(
                e -> controller.logout()
        );

        addWindowListener(new WindowAdapter() {

            @Override
            public void windowClosing(WindowEvent e) {

                controller.shutdown();
            }
        });
    }

    public void setRooms(List<RoomInfo> rooms) {
        // Bổ sung danh sách phòng trong AT02.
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