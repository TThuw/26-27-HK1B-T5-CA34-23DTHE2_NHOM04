package vn.edu.hutech.groupchat.client;

import javax.swing.SwingUtilities;

public class ClientMain {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(
                () -> new ClientController().start()
        );
    }
}
