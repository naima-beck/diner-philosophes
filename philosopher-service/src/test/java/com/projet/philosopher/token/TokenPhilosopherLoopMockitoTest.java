package com.projet.philosopher.token;

import com.projet.philosopher.token.network.HttpProtocolPeers;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** §4.1 : commandes START / STOP / RESET (Kafka), avec la boucle et le protocole simulés par Mockito. */
@ExtendWith(MockitoExtension.class)
class TokenPhilosopherLoopMockitoTest {

    @Mock
    TokenProtocol protocol;
    @Mock
    HttpProtocolPeers peers;
    @Mock
    TokenPhilosopherLoop loop;

    @Test
    void reset_abandonneLesEnvoisEnCoursPuisRemetLeProtocoleAZero() {
        when(protocol.generation()).thenReturn(2L);
        TokenPhilosopherLoop real = new TokenPhilosopherLoop(protocol, peers, 10, 10, 10, 10);

        real.resetCommand(3);

        InOrder order = inOrder(peers, protocol);
        order.verify(peers).cancelPending();
        order.verify(protocol).reset(3);
    }

    @Test
    void resetDejaTraite_ignore() {
        when(protocol.generation()).thenReturn(3L);
        TokenPhilosopherLoop real = new TokenPhilosopherLoop(protocol, peers, 10, 10, 10, 10);

        real.resetCommand(3);   // Kafka peut livrer deux fois la même commande

        verify(protocol, never()).reset(anyLong());
        verifyNoInteractions(peers);
    }

    @Test
    void ecouteurDeCommandes_routeChaqueCommandeEtIgnoreLesAutresPhilosophes() {
        PhilosopherCommandListener listener = new PhilosopherCommandListener(loop, new ObjectMapper(), 2);

        listener.onCommand("{\"command\":\"START\"}", "all");
        listener.onCommand("{\"command\":\"STOP\"}", "2");
        listener.onCommand("{\"command\":\"RESET\",\"gen\":7}", "all");
        listener.onCommand("{\"command\":\"START\"}", "3");        // adressée au philosophe 3
        listener.onCommand("pas du json", "all");
        listener.onCommand("{\"command\":\"DANSER\"}", "all");

        InOrder order = inOrder(loop);
        order.verify(loop).startCommand();
        order.verify(loop).stopCommand();
        order.verify(loop).resetCommand(7);
        order.verifyNoMoreInteractions();
    }
}
