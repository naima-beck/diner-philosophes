package com.projet.philosopher.token;

import com.projet.philosopher.events.ProtocolEvents;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;
import com.projet.philosopher.token.network.ProtocolPeers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static com.projet.philosopher.common.PhilosopherState.AVOIR_FAIM;
import static com.projet.philosopher.common.PhilosopherState.MANGER;
import static com.projet.philosopher.common.PhilosopherState.PENSER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * §4.1 du sujet : tests unitaires d'un philosophe isolé, avec Mockito.
 * Le réseau (ProtocolPeers) et Kafka (ProtocolEvents) sont des simulacres : on vérifie exactement
 * quels messages le philosophe 1 envoie et quels événements il publie, sans aucun autre philosophe.
 * Avec N = 5, le philosophe 1 veut les fourchettes 4 et 0, et détient au départ le jeton de la 0.
 */
@ExtendWith(MockitoExtension.class)
class TokenProtocolMockitoTest {

    @Mock
    ProtocolPeers peers;
    @Mock
    ProtocolEvents events;

    TokenProtocol p1;

    @BeforeEach
    void setUp() {
        p1 = new TokenProtocol(1, 5, peers, events);
    }

    // ------------------------------------------------------------------ demandes horodatées

    @Test
    void avoirFaim_publieHungryEtDiffuseUneDemandeHorodateeAuxQuatreAutres() {
        p1.becomeHungry();

        verify(events).emit("HUNGRY", 1, List.of());
        RequestMessage expected = new RequestMessage(1, 1, List.of(4, 0), 0);
        for (int q = 2; q <= 5; q++) {
            verify(peers).sendRequest(q, expected);
        }
        verify(peers, never()).sendRequest(eq(1), any());
        verify(events, never()).emit(eq("EATING"), anyLong(), any());
        assertEquals(AVOIR_FAIM, p1.state());
    }

    @Test
    void horlogeDeLamport_laDemandeEstHorodateeApresLeDernierMessageRecu() {
        p1.onRelease(new ReleaseMessage(3, 4, 10));   // horloge = max(0, 10) + 1 = 11
        p1.becomeHungry();                           // demande à 12

        verify(peers).sendRequest(eq(2), argThat(r -> r.ts() == 12));
    }

    @Test
    void retransmission_renvoieLaMemeDemandeTantQueLePhilosopheAFaim() {
        p1.becomeHungry();
        p1.retransmitRequest();

        verify(peers, times(2)).sendRequest(eq(2), argThat(r -> r.ts() == 1));
    }

    // ------------------------------------------------------------------ gestion des jetons

    @Test
    void philosopheQuiPense_cedeSonJetonAuDemandeur() {
        p1.onRequest(new RequestMessage(2, 3, List.of(0, 1)));

        ArgumentCaptor<TokenMessage> token = ArgumentCaptor.forClass(TokenMessage.class);
        verify(peers).sendToken(eq(2), token.capture());
        assertEquals(0, token.getValue().forkId());
        assertEquals(1, token.getValue().epoch(), "premier transfert de la fourchette 0");
        assertEquals(List.of(), p1.view().tokens());
    }

    @Test
    void philosopheAFaimMaisMoinsPrioritaire_cedeQuandMeme() {
        p1.onRelease(new ReleaseMessage(3, 4, 10));
        p1.becomeHungry();                                          // ma demande : ts = 12
        p1.onRequest(new RequestMessage(2, 5, List.of(0, 1)));      // la sienne : ts = 5, plus ancienne

        verify(peers).sendToken(eq(2), argThat(t -> t.forkId() == 0));
        assertEquals(AVOIR_FAIM, p1.state());
    }

    @Test
    void philosopheAFaimEtPlusPrioritaire_garde() {
        p1.becomeHungry();                                          // ts = 1
        p1.onRequest(new RequestMessage(2, 7, List.of(0, 1)));

        verify(peers, never()).sendToken(anyInt(), any());
    }

    @Test
    void lesDeuxJetons_publieEatingAvecLesDeuxFourchettes() {
        p1.becomeHungry();
        p1.onToken(new TokenMessage(5, 4, 1, 3));

        verify(events).emit(eq("EATING"), anyLong(), eq(List.of(4, 0)));
        assertEquals(MANGER, p1.state());
    }

    @Test
    void jetonEnDouble_ignore() {
        p1.becomeHungry();
        p1.onToken(new TokenMessage(5, 4, 1, 3));
        p1.onToken(new TokenMessage(5, 4, 1, 3));

        verify(events, times(1)).emit(eq("EATING"), anyLong(), any());
    }

    // ------------------------------------------------------------------ attribution et libération

    @Test
    void pendantLeRepas_neCedeRien_puisDoneAvantDeCederAuDemandeur() {
        p1.becomeHungry();
        p1.onToken(new TokenMessage(5, 4, 1, 3));
        p1.onRequest(new RequestMessage(2, 20, List.of(0, 1)));
        verify(peers, never()).sendToken(anyInt(), any());           // on ne coupe jamais un repas

        p1.finishMeal();

        // DONE, puis attente que Kafka l'ait reçu, puis seulement cession du jeton (sinon fausse violation au moniteur)
        InOrder order = inOrder(events, peers);
        order.verify(events).emit(eq("DONE"), anyLong(), eq(List.of()));
        order.verify(events).awaitDelivered();
        order.verify(peers).sendToken(eq(2), argThat(t -> t.forkId() == 0));
        for (int q = 2; q <= 5; q++) {
            verify(peers).sendRelease(eq(q), argThat(r -> r.from() == 1 && r.reqTs() == 1));
        }
        assertEquals(PENSER, p1.state());
    }

    @Test
    void resetPendantLAttenteDeKafka_neCedeRienDeuxFois() {
        p1.becomeHungry();
        p1.onToken(new TokenMessage(5, 4, 1, 3));
        p1.onRequest(new RequestMessage(2, 20, List.of(0, 1)));
        org.mockito.Mockito.doAnswer(inv -> {
            p1.reset(1);                     // RESET reçu pendant que le DONE part vers Kafka
            return null;
        }).when(events).awaitDelivered();

        p1.finishMeal();

        verify(peers, never()).sendToken(anyInt(), any());
        verify(peers, never()).sendRelease(anyInt(), any());
        assertEquals(List.of(0), p1.view().tokens());
        assertEquals(PENSER, p1.state());
    }

    @Test
    void reset_rendLeJetonDeDepartEtOublieLesDemandes() {
        p1.onRequest(new RequestMessage(2, 3, List.of(0, 1)));     // cède la fourchette 0
        p1.reset(1);

        assertEquals(List.of(0), p1.view().tokens());
        assertEquals(List.of(), p1.view().known());
        assertEquals(PENSER, p1.state());
    }

    // ------------------------------------------------------------------ erreurs

    @Test
    void messagesInvalides_refusesSansRienEnvoyerNiPublier() {
        assertThrows(IllegalArgumentException.class, () -> p1.onRequest(new RequestMessage(1, 3, List.of(0, 1))));
        assertThrows(IllegalArgumentException.class, () -> p1.onRequest(new RequestMessage(9, 3, List.of(0, 1))));
        assertThrows(IllegalArgumentException.class, () -> p1.onRequest(new RequestMessage(2, 3, List.of(0, 0))));
        assertThrows(IllegalArgumentException.class, () -> p1.onRequest(new RequestMessage(2, 3, List.of(0, 7))));
        assertThrows(IllegalArgumentException.class, () -> p1.onToken(new TokenMessage(2, 9, 1, 3)));
        assertThrows(IllegalArgumentException.class, () -> p1.onToken(new TokenMessage(2, 1, 0, 3)));
        assertThrows(IllegalArgumentException.class, () -> p1.onRelease(new ReleaseMessage(2, 0, 3)));
        assertThrows(IllegalStateException.class, () -> p1.finishMeal());

        verifyNoInteractions(peers, events);
        assertEquals(List.of(0), p1.view().tokens());
    }

    @Test
    void messageDUneAncienneGeneration_ignore_etDUneGenerationEnAvance_refuseEn409() {
        p1.reset(3);
        p1.onRequest(new RequestMessage(2, 3, List.of(0, 1), 2));
        verifyNoInteractions(peers);

        assertThrows(GenerationAheadException.class, () -> p1.onRequest(new RequestMessage(2, 3, List.of(0, 1), 4)));
        verifyNoInteractions(peers);
    }
}
