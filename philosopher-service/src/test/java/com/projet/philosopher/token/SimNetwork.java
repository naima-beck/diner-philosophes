package com.projet.philosopher.token;

import com.projet.philosopher.token.message.ProtocolView;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;
import com.projet.philosopher.token.network.ProtocolPeers;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.projet.philosopher.common.PhilosopherState.MANGER;

/**
 * Faux réseau pour les tests : les messages attendent dans une liste et c'est le test qui décide
 * de l'ordre de livraison (ordre quelconque, doublons, pertes). Tout se passe dans un seul thread : déterministe.
 */
final class SimNetwork {

    record Pending(int to, String kind, Object message) {
    }

    final int n;
    final TokenProtocol[] philo;
    final List<Pending> pending = new ArrayList<>();
    final List<String> events = new ArrayList<>();   // "philoId:EVENT"
    final int[] meals;

    SimNetwork(int n) {
        this.n = n;
        this.philo = new TokenProtocol[n + 1];
        this.meals = new int[n + 1];
        for (int p = 1; p <= n; p++) {
            final int id = p;
            philo[p] = new TokenProtocol(p, n, new ProtocolPeers() {
                @Override
                public void sendRequest(int to, RequestMessage m) {
                    pending.add(new Pending(to, "request", m));
                }

                @Override
                public void sendToken(int to, TokenMessage m) {
                    pending.add(new Pending(to, "token", m));
                }

                @Override
                public void sendRelease(int to, ReleaseMessage m) {
                    pending.add(new Pending(to, "release", m));
                }
            }, (event, clock, forks) -> {
                events.add(id + ":" + event);
                if (event.equals("DONE")) {
                    meals[id]++;
                }
            });
        }
    }

    void deliver(Pending m) {
        TokenProtocol target = philo[m.to()];
        switch (m.kind()) {
            case "request" -> target.onRequest((RequestMessage) m.message());
            case "token" -> target.onToken((TokenMessage) m.message());
            default -> target.onRelease((ReleaseMessage) m.message());
        }
        checkExclusion();
    }

    /** Livre le plus ancien message en attente. */
    boolean deliverOldest() {
        if (pending.isEmpty()) {
            return false;
        }
        deliver(pending.remove(0));
        return true;
    }

    void deliverAll() {
        int guard = 0;
        while (deliverOldest()) {
            if (++guard > 100000) {
                throw new IllegalStateException("boucle de messages");
            }
        }
    }

    /** Invariant : deux philosophes qui mangent n'ont aucune fourchette en commun. */
    void checkExclusion() {
        for (int a = 1; a <= n; a++) {
            for (int b = a + 1; b <= n; b++) {
                ProtocolView va = philo[a].view();
                ProtocolView vb = philo[b].view();
                if (va.state() == MANGER && vb.state() == MANGER) {
                    for (int f : va.myReq().forks()) {
                        if (vb.myReq().forks().contains(f)) {
                            throw new AssertionError("VIOLATION : " + a + " et " + b + " mangent avec la fourchette " + f);
                        }
                    }
                }
            }
        }
    }

    /** Vrai si le philosophe p a le jeton de la fourchette f. */
    boolean holds(int p, int f) {
        return philo[p].view().tokens().contains(f);
    }

    /**
     * Compte les jetons de f : ceux détenus + ceux en vol qui seraient acceptés par leur destinataire
     * (epoch plus récente que celle qu'il connaît ; les doublons en retard ne comptent pas). Doit toujours valoir 1.
     */
    int tokenCount(int f) {
        int c = 0;
        for (int p = 1; p <= n; p++) {
            if (holds(p, f)) {
                c++;
            }
        }
        java.util.Set<String> live = new java.util.HashSet<>();
        for (Pending m : pending) {
            if (m.kind().equals("token")) {
                TokenMessage t = (TokenMessage) m.message();
                if (t.forkId() == f && t.epoch() > philo[m.to()].view().epochs().get(f)) {
                    live.add(m.to() + ":" + t.epoch());
                }
            }
        }
        return c + live.size();
    }

    static Random random(long seed) {
        return new Random(seed);
    }
}
