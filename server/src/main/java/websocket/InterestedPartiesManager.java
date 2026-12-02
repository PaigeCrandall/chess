package websocket;

import com.google.gson.Gson;
import exceptions.DataAccessException;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.util.*;

public class InterestedPartiesManager {
    public final Map<Integer, Map<String, UserConnection>> connections = new HashMap<>();

    public void add(Integer gameID, UserConnection connection) {
        connections.computeIfAbsent(gameID, k -> new HashMap<>())
                .put(connection.authToken(), connection);
    }

    public void remove(Integer gameID, UserConnection connection) {
        connections.getOrDefault(gameID, Collections.emptyMap()).remove(connection.authToken());
    }

    public boolean contains(int gameId, String authToCheck) {
        for (String authToken : connections.getOrDefault(gameId, Collections.emptyMap()).keySet()) {
            if (authToken.equals(authToCheck)) {
                return true;
            }
        }
        return false;
    }

    public UserConnection getConnection(int gameId, String authToken) throws DataAccessException {
        try {
            return connections.get(gameId).get(authToken);
        } catch (Exception e) {
            throw new DataAccessException("There is a problem finding your connection.");
        }
    }

    public void broadcast(Integer gameID, UserConnection excludeSender, ServerMessage notification) throws IOException {
        Map<String, UserConnection> interestedParties = connections.get(gameID);
//        System.out.println("Sending: " + notification.getServerMessageType() + ": " + notification.getServerMessage());
//        System.out.println("Excluded sender: " + (excludeSender!=null?excludeSender.username():"none"));
//        for (UserConnection userConnection : interestedParties.values()) {
//            System.out.println(userConnection.username());
//        }
//        for (UserConnection userConnection : interestedParties.values()) {
//            if (userConnection.session().isOpen()) {
//                if (excludeSender==null) {
//                    System.out.println(userConnection.username() + " should receive the message");
//                }
//                else {
//                    if (excludeSender.authToken().equals(userConnection.authToken())) {
//                        System.out.println(userConnection.username() + " should NOT receive the message");
//                    }
//                    else {
//                        System.out.println(userConnection.username() + " should receive the message");
//                    }
//                }
//                if (excludeSender==null||!excludeSender.equals(userConnection)) {
//                    System.out.println(userConnection.username() + " is receiving a " + notification.getServerMessageType() + " message: " + notification.getServerMessage());
//                }
//            }
//        }
//        System.out.println();
        for (UserConnection userConnection : interestedParties.values()) {
            if (userConnection.session().isOpen()) {
                if (excludeSender==null||!excludeSender.equals(userConnection)) {
                    userConnection.session().getRemote().sendString(new Gson().toJson(notification, ServerMessage.class));
                }
            }
        }
    }
}
