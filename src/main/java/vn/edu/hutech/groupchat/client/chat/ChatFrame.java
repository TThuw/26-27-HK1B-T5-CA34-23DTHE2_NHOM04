package vn.edu.hutech.groupchat.client.chat;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Color;
import java.awt.Font;
import java.awt.FlowLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Objects;
import javax.swing.*;
import vn.edu.hutech.groupchat.client.ClientController;
import vn.edu.hutech.groupchat.common.ChatMessage;

public class ChatFrame extends JFrame {

    private static final Color BACKGROUND = new Color(0xF0F3F9);
    private static final Color NAVY = new Color(0x17283F);
    private static final Color MUTED = new Color(0x54647A);
    private static final Color PRIMARY = new Color(0x5352CE);
    private final ClientController controller;
    private final long roomId;
    private final ChatPanel chatPanel;
    private final JTextField input = new JTextField();
    private final JButton send = new JButton("Gửi");
    private final JButton reload = new JButton("Tải lại lịch sử");
    private final JButton leave = new JButton("Rời phòng");
    private final JLabel status = new JLabel();
    private final MemberListPanel memberPanel = new MemberListPanel();

    public ChatFrame(ClientController controller, long roomId,
                     String roomName, String nickname) {
        super("GroupChat - " + roomName);
        this.controller = Objects.requireNonNull(controller);
        this.roomId = roomId;
        chatPanel = new ChatPanel();

        JPanel top = new JPanel(new BorderLayout(8, 8));
        top.add(new JLabel("Phòng: " + roomName + " | Người dùng: " + nickname), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        actions.add(reload);
        actions.add(leave);
        top.add(actions, BorderLayout.EAST);
        top.setBackground(NAVY);
        top.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        JLabel heading = (JLabel) top.getComponent(0);
        heading.setForeground(Color.WHITE);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        actions.setOpaque(false);


        JPanel composer = new JPanel(new BorderLayout(8, 4));
        composer.add(input, BorderLayout.CENTER);
        composer.add(send, BorderLayout.EAST);
        JPanel bottom = new JPanel(new BorderLayout(4, 4));
        bottom.add(status, BorderLayout.NORTH);
        bottom.add(composer, BorderLayout.CENTER);
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(top, BorderLayout.NORTH);
        root.add(chatPanel, BorderLayout.CENTER);
        root.add(memberPanel, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);
        root.setBackground(BACKGROUND);
        bottom.setOpaque(false);
        composer.setOpaque(false);
        chatPanel.setBackground(Color.WHITE);
        status.setForeground(MUTED);
        send.setBackground(PRIMARY);
        send.setForeground(Color.WHITE);
        reload.setBackground(Color.WHITE);
        leave.setBackground(Color.WHITE);
        reload.setForeground(NAVY);
        leave.setForeground(NAVY);
        input.setBackground(Color.WHITE);
        input.setForeground(NAVY);
        setContentPane(root);

        status.setName("chatStatus");
        input.setName("chatInput");
        send.setName("sendChat");
        leave.setName("leaveRoom");
        reload.setName("requestHistory");
        send.addActionListener(e -> sendInput());
        input.addActionListener(e -> sendInput());
        leave.addActionListener(e -> controller.leaveRoom());
        reload.addActionListener(e -> controller.requestHistory());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                controller.logout();
            }
        });
        setInputEnabled(false);
        setMinimumSize(new Dimension(540, 360));
        setSize(780, 500);
        setLocationRelativeTo(null);
    }

    private void sendInput() {
        if (!send.isEnabled()) return;
        String content = input.getText();
        if (content.isBlank() || content.length() > 1000) {
            showError("Tin nhắn phải có nội dung và không quá 1.000 ký tự.");
            return;
        }
        // Only the server-confirmed NEW_MESSAGE is rendered.
        status.setText("Sẵn sàng gửi tin nhắn.");
        controller.sendChat(content);
        input.setText("");
    }

    public void beginHistory() {
        chatPanel.beginHistory();
        setInputEnabled(false);
    }

    public void appendMessage(ChatMessage message) {
        if (message != null && message.roomId() == roomId) {
            chatPanel.appendMessage(message);
        }
    }

    public void replaceMembers(List<String> snapshot) {
        memberPanel.replaceMembers(snapshot);
    }

    public void appendSystemEvent(String event, String nickname) {
        chatPanel.appendSystemEvent(event, nickname);
    }

    public void showError(String message) {
        status.setText("Lỗi: " + message);
    }

    public void setInputEnabled(boolean enabled) {
        input.setEnabled(enabled);
        send.setEnabled(enabled);
        reload.setEnabled(enabled);
        status.setText(enabled ? "Sẵn sàng gửi tin nhắn." : "Đang tải lịch sử...");
        if (enabled && isShowing()) input.requestFocusInWindow();
    }
}
