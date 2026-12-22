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
            new JButton("Tạo phòng");

    private final JButton btnRefresh =
            new JButton("Làm mới");

    private final JButton btnJoin =
            new JButton("Tham gia");

    private final JButton btnLogout =
            new JButton("Đăng xuất");

    private boolean busy;
    private boolean joined;

    public RoomListFrame(
            ClientController controller,
            String nickname
    ) {

        this.controller = controller;

        setTitle("Group Chat - Danh sách phòng");
        setSize(650, 420);
        setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        initUI(nickname);
        initEvents();
    }

    private void initUI(String nickname) {

        JPanel main = new JPanel(new BorderLayout(10, 10));

        main.setBorder(
                BorderFactory.createEmptyBorder(
                        15, 15, 15, 15
                )
        );

        JPanel header = new JPanel(new BorderLayout());

        JLabel title = new JLabel("DANH SÁCH PHÒNG");
        title.setFont(new Font("Dialog", Font.BOLD, 22));

        JLabel welcome = new JLabel("Xin chào, " + nickname);

        header.add(title, BorderLayout.WEST);
        header.add(welcome, BorderLayout.EAST);

        roomList.setSelectionMode(
                ListSelectionModel.SINGLE_SELECTION
        );

        roomList.setFont(
                new Font("Dialog", Font.PLAIN, 14)
        );

        roomList.setCellRenderer(new DefaultListCellRenderer() {

            @Override
            public Component getListCellRendererComponent(
                    JList<?> list,
                    Object value,
                    int index,
                    boolean isSelected,
                    boolean cellHasFocus
            ) {

                super.getListCellRendererComponent(
                        list, value, index,
                        isSelected, cellHasFocus
                );

                if (value instanceof RoomInfo room) {

                    setText(
                            room.roomName()
                            + " - "
                            + room.memberCount()
                            + " thành viên"
                    );
                }

                setBorder(
                        BorderFactory.createEmptyBorder(
                                10, 10, 10, 10
                        )
                );

                return this;
            }
        });

        JScrollPane scrollPane = new JScrollPane(roomList);

        scrollPane.setBorder(
                BorderFactory.createTitledBorder(
                        "Phòng hiện có"
                )
        );

        JPanel buttons = new JPanel(
                new FlowLayout(FlowLayout.CENTER, 10, 5)
        );

        buttons.add(btnCreate);
        buttons.add(btnRefresh);
        buttons.add(btnJoin);
        buttons.add(btnLogout);

        main.add(header, BorderLayout.NORTH);
        main.add(scrollPane, BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);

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

        updateButtons();
    }

    public void setRooms(List<RoomInfo> rooms) {

        model.clear();

        for (RoomInfo room : rooms) {
            model.addElement(room);
        }

        roomList.clearSelection();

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

        JButton logout = new JButton("Đăng xuất");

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