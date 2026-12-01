package websocket;

import chess.*;
import com.google.gson.Gson;
import dataaccess.DataAccess;
import exceptions.*;
import io.javalin.websocket.*;
import model.GameData;
import org.eclipse.jetty.websocket.api.Session;
import org.jetbrains.annotations.NotNull;
import websocket.commands.UserGameCommand;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.util.*;

public class WebSocketHandler  implements WsConnectHandler, WsMessageHandler, WsCloseHandler {
    private final InterestedPartiesManager userConnections = new InterestedPartiesManager();

    DataAccess dataAccess;

    public WebSocketHandler(DataAccess dataAccessImplementation) {
        this.dataAccess = dataAccessImplementation;
    }

    @Override
    public void handleConnect(WsConnectContext ctx) {
        System.out.print("Websocket connected :)\n");
        ctx.enableAutomaticPings();
    }

    @Override
    public void handleMessage(@NotNull WsMessageContext ctx) {
        String jsonCommand = ctx.message();
        UserGameCommand userCommand = new Gson().fromJson(jsonCommand, UserGameCommand.class);
//        System.out.println(ctx.message());
        try {
            switch (userCommand.getCommandType()) {
                case UserGameCommand.CommandType.CONNECT:
                    connectUser(userCommand, ctx.session);
                    break;
                case UserGameCommand.CommandType.LEAVE:
                    removeUserFromGame(userCommand, ctx.session);
                    break;
                case UserGameCommand.CommandType.RESIGN:
                    resignPlayer(userCommand, ctx.session);
                    break;
                case UserGameCommand.CommandType.MAKE_MOVE:
                    movePiece(userCommand, ctx.session);
                    break;
            }
        } catch (IOException e) {
            handleBrokenConnection(userCommand, ctx.session);
        }
    }

    @Override
    public void handleClose(@NotNull WsCloseContext ctx) {
        System.out.println("Websocket closed");
    }

    public void handleBrokenConnection(UserGameCommand userCommand, Session session) {
        System.out.println("Error: Client disconnected unexpectedly.");
        try {
            UserConnection userConnection = userConnections.getConnection(userCommand.getGameID(), "Username");
            userConnections.remove(userCommand.getGameID(), userConnection);
        } catch(DataAccessException e) {
            System.out.println("Error: The user connection could not be found.");
        } finally {
            if (session.isOpen()) {
                session.close();
            }
        }
    }


    public UserConnection formatUserConnection(UserGameCommand command, Session session) throws DataAccessException {
        String username = dataAccess.getAuthData(command.getAuthToken()).username();
        UserConnection.Role role = UserConnection.Role.OBSERVER;
        if (((dataAccess.getGame(command.getGameID()).whiteUsername()!=null) &&
                (dataAccess.getGame(command.getGameID()).whiteUsername().equals(dataAccess.getAuthData(command.getAuthToken()).username())))) {
            role = UserConnection.Role.WHITE_PLAYER;
        }
        if ((dataAccess.getGame(command.getGameID()).blackUsername()!=null) &&
                (dataAccess.getGame(command.getGameID()).blackUsername().equals(dataAccess.getAuthData(command.getAuthToken()).username()))) {
            role = UserConnection.Role.BLACK_PLAYER;
        }
        UserConnection userConnection = new UserConnection(username, command.getAuthToken(), role, session);
        userConnections.add(command.getGameID(), userConnection);
        return userConnection;
    }

    public void sendLoadGame(UserConnection userToSendTo, int gameID) throws DataAccessException, IOException {
        GameData game = dataAccess.getGame(gameID);
        ServerMessage loadGame = new ServerMessage(ServerMessage.ServerMessageType.LOAD_GAME, new Gson().toJson(game));
        userToSendTo.send(loadGame);
    }

    public void sendError(Session session, String message) throws IOException {
        ServerMessage errorMessage = new ServerMessage(ServerMessage.ServerMessageType.ERROR, message);
        String jsonError = new Gson().toJson(errorMessage);
        session.getRemote().sendString(jsonError);
    }

    public void checkUserPermissions(UserGameCommand command) throws UnauthorizedException, DataAccessException {
        if ((dataAccess.getAuthData(command.getAuthToken())==null)) {
            throw new UnauthorizedException("Invalid authorization. Please log in to continue");
        }
        else if (dataAccess.getGame(command.getGameID())==null) {
            throw new DataAccessException("This game does not exist.");
        }
    }

    public void connectUser(UserGameCommand command, Session session) throws IOException {
        try {
            checkUserPermissions(command);

            // add user to connections
            UserConnection userConnection = formatUserConnection(command, session);

            // send notification to all the other players and observers
            List<UserConnection> excludeSender = List.of(userConnection);
            String message = userConnection.username() + " has joined the game as a " + userConnection.role().name().toLowerCase();
            ServerMessage notification = new ServerMessage(ServerMessage.ServerMessageType.NOTIFICATION, message);
            userConnections.broadcast(command.getGameID(), excludeSender, notification);

            // send load game to the player
            sendLoadGame(userConnection, command.getGameID());

        } catch (UnauthorizedException | DataAccessException e) {
            sendError(session, e.getMessage());
        }
    }

    public void removeUserFromGame(UserGameCommand command, Session session) throws IOException {
        try {
            checkUserPermissions(command);
            if (!userConnections.contains(command.getGameID(), dataAccess.getAuthData(command.getAuthToken()).username())) {
                throw new UnauthorizedException("The user is not in the game, so they cannot be removed from it.");
            }

            // get the user's connection
            UserConnection userConnection = userConnections.getConnection(command.getGameID(), dataAccess.getAuthData(command.getAuthToken()).username());

            // send notification to all the other players and observers
            List<UserConnection> excludeSender = List.of(userConnection);
            String message = userConnection.username() + " has left the game.";
            ServerMessage notification = new ServerMessage(ServerMessage.ServerMessageType.NOTIFICATION, message);
            userConnections.broadcast(command.getGameID(), excludeSender, notification);

            // remove player from the game
            if (!userConnection.role().equals(UserConnection.Role.OBSERVER)) {
                GameData gameToLeave = dataAccess.getGame(command.getGameID());
                GameData updatedGame = getUpdatedGameAfterLeave(gameToLeave, userConnection);
                dataAccess.updateGame(updatedGame);
            }

            // remove the user from the connections
            userConnections.remove(command.getGameID(), userConnection);

            if (session.isOpen()) {
                session.close();
            }

        } catch (UnauthorizedException | DataAccessException e) {
            sendError(session, e.getMessage());
        }
    }


    @NotNull
    private static GameData getUpdatedGameAfterLeave(GameData gameToLeave, UserConnection userConnection) {
        String newWhiteUsername = gameToLeave.whiteUsername();
        String newBlackUsername = gameToLeave.blackUsername();
        if (userConnection.role().equals(UserConnection.Role.BLACK_PLAYER)) {
            newBlackUsername = null;
        }
        if (userConnection.role().equals(UserConnection.Role.WHITE_PLAYER)) {
            newWhiteUsername = null;
        }
        return new GameData(
                gameToLeave.gameID(),
                newWhiteUsername,
                newBlackUsername,
                gameToLeave.gameName(),
                gameToLeave.game(),
                gameToLeave.winner()
        );
    }

    public void resignPlayer(UserGameCommand command, Session session) throws IOException {
        try {
            checkUserPermissions(command);

            // update the game to mark it as finished and mark the winner as the player who did not resign
            UserConnection userConnection = userConnections.getConnection(command.getGameID(), dataAccess.getAuthData(command.getAuthToken()).username());

            GameData gameToLoose = dataAccess.getGame(command.getGameID());
            GameData newGame = getUpdatedGameAfterResign(gameToLoose, userConnection);
            dataAccess.updateGame(newGame);
            System.out.println("Game to loose: " + gameToLoose);
            System.out.println("New game: " + newGame);
            System.out.println("Database game: " + dataAccess.getGame(command.getGameID()));

            // send a load game to all the players
            for (UserConnection clientConnection : userConnections.getConnectionsForGame(command.getGameID())) {
                sendLoadGame(clientConnection, command.getGameID());
            }

            // send notification to all the players
            String message = (userConnection.username() + " has resigned! " +
                    (newGame.winner() != null ? newGame.winner() : "The Little Man Who Wasn't There") + " has won the game!");
            ServerMessage notification = new ServerMessage(ServerMessage.ServerMessageType.NOTIFICATION, message);
            userConnections.broadcast(command.getGameID(), List.of(), notification);
        } catch (DataAccessException | UnauthorizedException e) {
            sendError(session, e.getMessage());
        }
    }

    private static GameData getUpdatedGameAfterResign(GameData gameToLoose, UserConnection userConnection) {
        String winner = gameToLoose.blackUsername();
        if (userConnection.role()==UserConnection.Role.BLACK_PLAYER) {
            winner = gameToLoose.whiteUsername();
        }
        System.out.println("Winner: " + winner);
        return new GameData(
                gameToLoose.gameID(),
                gameToLoose.whiteUsername(),
                gameToLoose.blackUsername(),
                gameToLoose.gameName(),
                gameToLoose.game(),
                winner
        );
    }

    public String createStringRepresentationOfMove(ChessMove move, ChessGame.TeamColor color) {
        ChessPosition start = move.getStartPosition();
        ChessPosition end = move.getEndPosition();
        int startRow = start.getRow();
        String startColumn = String.valueOf((char) ('a' + start.getColumn() - 1));
        String endColumn = String.valueOf((char) ('a' + end.getColumn() - 1));
        int endRow = end.getRow();
        return "from " + startColumn + startRow + " to " + endColumn + endRow;
    }

    public void movePiece(UserGameCommand moveCommand, Session session) throws IOException {
        try {
            // make sure the game exists and the player has a valid auth token
            checkUserPermissions(moveCommand);
            UserConnection userConnection = userConnections.getConnection(moveCommand.getGameID(), dataAccess.getAuthData(moveCommand.getAuthToken()).username());
            // get the game we're working on
            GameData gameData = dataAccess.getGame(moveCommand.getGameID());
            ChessGame chessGame = gameData.game();

            // make sure the game is not over
            if (gameData.winner() != null) {
                sendError(session, "Error: The game is already over; you cannot move a piece.");
                return;
            }
            // make sure the player is a player (not an observer)
            if (userConnection.role()==UserConnection.Role.OBSERVER) {
                sendError(session, "Error: An observer cannot move a piece.");
                return;
            }
            // make sure it's their turn
            ChessGame.TeamColor teamTurn = chessGame.getTeamTurn();
            if ((userConnection.role()==UserConnection.Role.WHITE_PLAYER&&teamTurn!= ChessGame.TeamColor.WHITE) ||
                    (userConnection.role()==UserConnection.Role.BLACK_PLAYER&&teamTurn!= ChessGame.TeamColor.BLACK)) {
                sendError(session, "Error: It is not your turn.");
                return;
            }

            // move the piece
            chessGame.makeMove(moveCommand.getMove());
            dataAccess.updateGame(new GameData(
                    gameData.gameID(),
                    gameData.whiteUsername(),
                    gameData.blackUsername(),
                    gameData.gameName(),
                    chessGame
            ));

            // send a notification to other clients that a move was made
            List<UserConnection> excludeSender = List.of(userConnection);
            String message = userConnection.username() + " has moved " + createStringRepresentationOfMove(moveCommand.getMove(), chessGame.getTeamTurn());
            ServerMessage notification = new ServerMessage(ServerMessage.ServerMessageType.NOTIFICATION, message);
            userConnections.broadcast(moveCommand.getGameID(), excludeSender, notification);

            // send a load game to all clients
            for (UserConnection clientConnection : userConnections.getConnectionsForGame(moveCommand.getGameID())) {
                sendLoadGame(clientConnection, moveCommand.getGameID());
            }

            // If move resulted in a check, stalemate, or checkmate, send a notification
            notifyAboutChecks(moveCommand.getGameID(), chessGame);

        } catch (UnauthorizedException | DataAccessException | InvalidMoveException e) {
            sendError(session, e.getMessage());
        }
    }

    private void notifyAboutChecks(int gameID, ChessGame chessGame) throws IOException {
        ChessGame.TeamColor teamTurn = chessGame.getTeamTurn();
        ChessGame.TeamColor oppositeTeamTurn = (chessGame.getTeamTurn()==ChessGame.TeamColor.WHITE?ChessGame.TeamColor.BLACK:ChessGame.TeamColor.WHITE);
        String checkStatusMessage = null;
        if (chessGame.isInCheckmate(teamTurn)) {
            checkStatusMessage = teamTurn + " is in Checkmate.";
        }
        else if (chessGame.isInCheckmate(oppositeTeamTurn)) {
            checkStatusMessage = oppositeTeamTurn + " is in Checkmate.";
        }
        else if (chessGame.isInStalemate(teamTurn)) {
            checkStatusMessage = teamTurn + " is in stalemate.";
        }
        else if (chessGame.isInStalemate(oppositeTeamTurn)) {
            checkStatusMessage = oppositeTeamTurn + " is in stalemate.";
        }
        else if (chessGame.isInCheck(teamTurn)) {
            checkStatusMessage = teamTurn + " is in check.";
        }
        else if (chessGame.isInCheck(oppositeTeamTurn)) {
            checkStatusMessage = oppositeTeamTurn + " is in check.";
        }
        if (checkStatusMessage!=null) {
            ServerMessage checkStatusNotification = new ServerMessage(ServerMessage.ServerMessageType.NOTIFICATION, checkStatusMessage);
            userConnections.broadcast(gameID, List.of(), checkStatusNotification);
        }
    }

}