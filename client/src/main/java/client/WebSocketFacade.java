package client;

import chess.ChessMove;
import com.google.gson.Gson;
import jakarta.websocket.*;
import websocket.commands.UserGameCommand;
import websocket.messages.Notification;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

public class WebSocketFacade extends Endpoint {
    Session session;
    ServerMessageObserver notificationHandler;

    WebSocketFacade(String url, ServerMessageObserver notificationHandler) throws Exception {
        try {
            url = url.replace("http", "ws");
            URI socketURI = new URI(url + "/ws");
            this.notificationHandler = notificationHandler;

            WebSocketContainer container = ContainerProvider.getWebSocketContainer();
            this.session = container.connectToServer(this, socketURI);

            //set message handler
            this.session.addMessageHandler(new MessageHandler.Whole<String>() {
                @Override
                public void onMessage(String message) {
                    ServerMessage notification = new Gson().fromJson(message, ServerMessage.class);
                    notificationHandler.notify(notification);
                }
            });
        } catch (DeploymentException | IOException | URISyntaxException ex) {
            throw new Exception(ex.getMessage());
        }
    }

    @Override
    public void onOpen(Session session, EndpointConfig endpointConfig) {
    }

    // here would be methods for connect, resign, leave, move
    public void sendHello(String greeting) {
        try {
            this.session.getBasicRemote().sendText(greeting);
        }
        catch (Exception e) {
            System.out.println("error in sending greeting");
        }
    }

    public void sendRequest(UserGameCommand command) {
        try {
            String jsonCommand = new Gson().toJson(command);
            this.session.getBasicRemote().sendText(jsonCommand);
        }
        catch (Exception e) {
            System.out.println("Error in sending connect request from client\n" + e);
        }
    }

    public void sendConnectRequest(int gameId, String authToken) {
        UserGameCommand connectCommand = new UserGameCommand(UserGameCommand.CommandType.CONNECT, authToken, gameId);
        sendRequest(connectCommand);
    }

    public void sendLeaveGameRequest(String authToken, int gameId) {
        UserGameCommand leaveCommand = new UserGameCommand(UserGameCommand.CommandType.LEAVE, authToken, gameId);
        sendRequest(leaveCommand);
    }

    public void sendResignRequest(String authToken, int gameId) {
        UserGameCommand resignCommand = new UserGameCommand(UserGameCommand.CommandType.RESIGN, authToken, gameId);
        sendRequest(resignCommand);
    }

    public void sendMoveRequest(String authToken, int gameId, ChessMove move) {
        UserGameCommand moveCommand = new UserGameCommand(
                UserGameCommand.CommandType.MAKE_MOVE,
                authToken, gameId, move
        );
        sendRequest(moveCommand);
    }


}
