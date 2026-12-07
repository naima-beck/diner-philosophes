package com.projet.philosopher.token;

import com.projet.philosopher.common.PhilosopherState;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;
import com.projet.philosopher.token.network.ProtocolPeers;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import static com.projet.philosopher.common.PhilosopherState.AVOIR_FAIM;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * §4.4 du sujet : limite connue du protocole (CONTRACT.md §5.6), écrite sous forme de test pour la documenter.
 * Un philosophe qui détient un jeton tombe définitivement : ce jeton est perdu, et ceux qui ont besoin de
 * cette fourchette attendent pour toujours (famine). Les autres continuent de manger.
 * C'est la différence principale avec ZooKeeper, où la fourchette est libérée à l'expiration de la session
 * (ZooKeeperForkClientTest#philosopheTombeEnTenantUneFourchette_saSessionExpireEtLaFourchetteSeLibere).
 */
class TokenProtocolCrashTest {

    /** Réseau synchrone, un message à la fois ; les messages vers un philosophe tombé sont perdus. */
    private static final class Net implements ProtocolPeers {
        final TokenProtocol[] philo;
        final boolean[] down;
        final Deque<Runnable> queue = new ArrayDeque<>();

        Net(int n) {
            philo = new TokenProtocol[n + 1];
            down = new boolean[n + 1];
            for (int p = 1; p <= n; p++) philo[p] = new TokenProtocol(p, n, this, (e, c, f) -> { });
        }

        private void send(int to, Runnable r) {
            if (!down[to]) queue.add(r);
        }

        @Override
        public void sendRequest(int to, RequestMessage m) {
            send(to, () -> philo[to].onRequest(m));
        }

        @Override
        public void sendToken(int to, TokenMessage m) {
            send(to, () -> philo[to].onToken(m));
        }

        @Override
        public void sendRelease(int to, ReleaseMessage m) {
            send(to, () -> philo[to].onRelease(m));
        }

        void drain() {
            while (!queue.isEmpty()) queue.poll().run();
        }
    }

    @Test
    void philosopheTombeAvecUnJeton_leJetonEstPerdu_sonVoisinNeMangePlusJamais_lesAutresSi() {
        // N = 5. Au départ, P2 détient le jeton de la fourchette 1, dont P3 a besoin ({1, 2}).
        Net net = new Net(5);
        net.down[2] = true;                              // P2 tombe définitivement, avec son jeton

        net.philo[3].becomeHungry();
        int mealsOfP5 = 0;
        for (int round = 0; round < 20; round++) {
            net.philo[3].retransmitRequest();             // P3 réclame sans cesse
            net.drain();
            net.philo[5].becomeHungry();                  // P5 ({3, 4}) ne dépend pas de P2
            net.drain();
            if (net.philo[5].state() == PhilosopherState.MANGER) {
                net.philo[5].finishMeal();
                net.drain();
                mealsOfP5++;
            }
        }

        assertEquals(AVOIR_FAIM, net.philo[3].state(), "P3 attend pour toujours la fourchette 1 (jeton perdu)");
        assertTrue(!net.philo[3].view().tokens().contains(1));
        assertEquals(20, mealsOfP5, "P5 n'a pas besoin de la fourchette perdue : il continue de manger");
        // Aucun survivant ne détient le jeton de la fourchette 1 : il n'existe plus que chez P2, tombé
        for (int p : List.of(1, 3, 4, 5)) {
            assertTrue(!net.philo[p].view().tokens().contains(1), "P" + p + " ne doit pas avoir le jeton 1");
        }
    }
}
