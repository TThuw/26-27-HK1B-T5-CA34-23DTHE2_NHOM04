package vn.edu.hutech.groupchat.client.chat;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Color;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

public class MemberListPanel extends JPanel {

    private final DefaultListModel<String> members = new DefaultListModel<>();
    private final JLabel count = new JLabel("0 thành viên");

    public MemberListPanel() {
        super(new BorderLayout(4, 4));
        setName("memberListPanel");
        setBackground(Color.WHITE);
        setBorder(BorderFactory.createTitledBorder("Thành viên"));
        setPreferredSize(new Dimension(155, 0));

        JList<String> list = new JList<>(members);
        list.setName("roomMembers");
        list.setForeground(new Color(0x17283F));
        count.setForeground(new Color(0x54647A));
        list.getAccessibleContext().setAccessibleName("Danh sách thành viên phòng");
        count.setName("memberCount");
        count.setLabelFor(list);
        add(count, BorderLayout.NORTH);
        add(new JScrollPane(list), BorderLayout.CENTER);
    }

    /** Replace the complete snapshot; never infer membership from chat events. */
    public void replaceMembers(List<String> snapshot) {
        members.clear();
        if (snapshot != null) {
            snapshot.stream().filter(java.util.Objects::nonNull)
                    .distinct().forEach(members::addElement);
        }
        count.setText(members.getSize() + " thành viên");
    }
}
