package vn.edu.hutech.groupchat.client;

import vn.edu.hutech.groupchat.common.RoomInfo;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;

public class RoomListFrame extends JFrame {

    private final ClientController controller;

    private final DefaultListModel<RoomInfo> model =
            new DefaultListModel<>();

    private final JList<RoomInfo> roomList =
            new JList<>(model);

    private final JButton btnCreate =
            ClientTheme.button("Tạo phòng", true);

    private final JButton btnRefresh =
            ClientTheme.button("Làm mới", false);

    private final JButton btnJoin =
            ClientTheme.button("Tham gia", true);

    private final JButton btnLogout =
            ClientTheme.button("Đăng xuất", false);

    private final JLabel roomCount = ClientTheme.label("0 phòng", 13, Font.PLAIN, ClientTheme.MUTED);

    private boolean busy;
    private boolean joined;

    public RoomListFrame(
            ClientController controller,
            String nickname
    ) {

        this.controller = controller;

        setTitle("Group Chat - Danh sách phòng");
        setSize(820, 550);
        setMinimumSize(new Dimension(640, 430));
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        initUI(nickname);
        initEvents();
    }

    private void initUI(String nickname) {

        JPanel main = ClientTheme.panel(new BorderLayout(0, 0), ClientTheme.BACKGROUND);

        JPanel header = ClientTheme.panel(new BorderLayout(12, 0), ClientTheme.NAVY);
        header.setBorder(BorderFactory.createEmptyBorder(20, 26, 20, 26));
        header.add(ClientTheme.label("GroupChat", 25, Font.BOLD, ClientTheme.WHITE), BorderLayout.WEST);

        JPanel account = ClientTheme.panel(new FlowLayout(FlowLayout.RIGHT, 14, 0), ClientTheme.NAVY);
        account.add(ClientTheme.label(nickname, 14, Font.BOLD, new Color(0xE1E8F3)));
        account.add(btnLogout);
        header.add(account, BorderLayout.EAST);

        JPanel body = ClientTheme.panel(new BorderLayout(0, 17), ClientTheme.BACKGROUND);
        body.setBorder(BorderFactory.createEmptyBorder(23, 26, 24, 26));

        JPanel heading = ClientTheme.panel(new BorderLayout(10, 0), ClientTheme.BACKGROUND);
        JPanel titles = ClientTheme.panel(new GridLayout(0, 1, 0, 5), ClientTheme.BACKGROUND);
        titles.add(ClientTheme.label("Danh sách phòng", 24, Font.BOLD, ClientTheme.TEXT));
        titles.add(roomCount);
        heading.add(titles, BorderLayout.WEST);

        JPanel actions = ClientTheme.panel(new FlowLayout(FlowLayout.RIGHT, 8, 0), ClientTheme.BACKGROUND);
        actions.add(btnRefresh);
        actions.add(btnCreate);
        heading.add(actions, BorderLayout.EAST);

        roomList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        roomList.setBackground(ClientTheme.WHITE);
        roomList.setForeground(ClientTheme.TEXT);
        roomList.setFixedCellHeight(68);
        roomList.setCellRenderer(new ListCellRenderer<RoomInfo>() {
            @Override
            public Component getListCellRendererComponent(JList<? extends RoomInfo> list,
                    RoomInfo room, int index, boolean selected, boolean focus) {
                Color bg = selected ? ClientTheme.SELECTED : ClientTheme.WHITE;
                JPanel row = ClientTheme.panel(new BorderLayout(14, 0), bg);
                row.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, ClientTheme.BORDER),
                        BorderFactory.createEmptyBorder(10, 16, 10, 16)));
                JLabel avatar = ClientTheme.label("#", 21, Font.BOLD, ClientTheme.PRIMARY);
                avatar.setHorizontalAlignment(SwingConstants.CENTER);
                avatar.setOpaque(true);
                avatar.setBackground(new Color(0xF0EEFC));
                avatar.setPreferredSize(new Dimension(45, 45));
                row.add(avatar, BorderLayout.WEST);

                JLabel name = ClientTheme.label(room.roomName(), 16, Font.BOLD, ClientTheme.TEXT);
                JPanel detail = ClientTheme.panel(new BorderLayout(), bg);
                detail.add(name, BorderLayout.CENTER);
                row.add(detail, BorderLayout.CENTER);
                row.add(ClientTheme.label(room.memberCount() + " thành viên", 13,
                        Font.PLAIN, ClientTheme.MUTED), BorderLayout.EAST);
                row.setToolTipText(room.roomName());
                return row;
            }
        });

        JScrollPane scrollPane = new JScrollPane(roomList);
        scrollPane.setViewportBorder(null);
        scrollPane.setBorder(BorderFactory.createLineBorder(ClientTheme.BORDER));
        scrollPane.getViewport().setBackground(ClientTheme.WHITE);

        JPanel footer = ClientTheme.panel(new BorderLayout(12, 0), ClientTheme.BACKGROUND);
        footer.add(ClientTheme.label("Chọn một phòng để tham gia trò chuyện.", 13,
                Font.PLAIN, ClientTheme.MUTED), BorderLayout.WEST);
        footer.add(btnJoin, BorderLayout.EAST);

        body.add(heading, BorderLayout.NORTH);
        body.add(scrollPane, BorderLayout.CENTER);
        body.add(footer, BorderLayout.SOUTH);

        main.add(header, BorderLayout.NORTH);
        main.add(body, BorderLayout.CENTER);
        setContentPane(main);

        updateButtons();
    }

    private void initEvents() {

        btnCreate.addActionListener(e -> createRoom());

        btnRefresh.addActionListener(
                e -> controller.refreshRooms()
        );

        btnJoin.addActionListener(e -> joinSelectedRoom());

        btnLogout.addActionListener(
                e -> controller.logout()
        );

        roomList.addListSelectionListener(
                e -> updateButtons()
        );

        addWindowListener(new WindowAdapter() {

            @Override
            public void windowClosing(WindowEvent e) {
                controller.logout();
            }
        });
    }

    private void createRoom() {

        String name = JOptionPane.showInputDialog(
                this,
                "Nhập tên phòng:",
                "Tạo phòng",
                JOptionPane.PLAIN_MESSAGE
        );

        if (name != null) {
            controller.createRoom(name);
        }
    }

    private void joinSelectedRoom() {

        RoomInfo room = roomList.getSelectedValue();

        if (room == null) {
            showError("Vui lòng chọn phòng.");
            return;
        }

        controller.joinRoom(room.roomId());
    }

    private void updateButtons() {

        boolean enabled = !busy && !joined;

        btnCreate.setEnabled(enabled);
        btnRefresh.setEnabled(enabled);

        roomList.setEnabled(enabled);

        btnJoin.setEnabled(
                enabled
                && roomList.getSelectedValue() != null
        );
    }

    void setBusy(boolean busy) {

        this.busy = busy;
        roomCount.setText(busy ? "Đang tải..." : model.size() + " phòng");

        updateButtons();
    }

    public void setRooms(List<RoomInfo> rooms) {

        model.clear();

        for (RoomInfo room : rooms) {
            model.addElement(room);
        }

        roomList.clearSelection();
        roomCount.setText(model.size() + " phòng");

        updateButtons();
    }

    // Trạng thái tạm thời nếu ChatFrame chưa hoàn thiện.
    void showJoinedRoom(
            String roomName,
            List<String> members
    ) {

        joined = true;
        busy = false;

        setTitle("Group Chat - " + roomName);

        JPanel panel = new JPanel(new BorderLayout(10, 10));

        panel.setBorder(
                BorderFactory.createEmptyBorder(
                        20, 20, 20, 20
                )
        );

        JLabel title = new JLabel(
                "Phòng: " + roomName,
                SwingConstants.CENTER
        );

        title.setFont(
                new Font("Dialog", Font.BOLD, 22)
        );

        JLabel status = new JLabel(
                "Đã tham gia phòng - "
                + members.size()
                + " thành viên",
                SwingConstants.CENTER
        );

        JLabel note = new JLabel(
                "Giao diện chat sẽ được tích hợp trong AT03.",
                SwingConstants.CENTER
        );

        JPanel center = new JPanel(new GridLayout(2, 1));

        center.add(status);
        center.add(note);

        JButton logout = ClientTheme.button("Đăng xuất", false);

        logout.addActionListener(
                e -> controller.logout()
        );

        panel.add(title, BorderLayout.NORTH);
        panel.add(center, BorderLayout.CENTER);
        panel.add(logout, BorderLayout.SOUTH);

        setContentPane(panel);
        revalidate();
        repaint();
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