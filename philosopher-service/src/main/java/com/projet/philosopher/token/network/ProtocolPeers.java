package com.projet.philosopher.token.network;

import com.projet.philosopher.token.TokenProtocol;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;

/**
 * Envoi de messages aux autres philosophes.
 * IMPORTANT : les trois méthodes doivent être NON BLOQUANTES (elles sont appelées pendant que
 * TokenProtocol tient son verrou). Elles se contentent de mettre le message en file d'envoi.
 */
public interface ProtocolPeers {
    void sendRequest(int to, RequestMessage message);

    void sendToken(int to, TokenMessage message);

    void sendRelease(int to, ReleaseMessage message);
}
