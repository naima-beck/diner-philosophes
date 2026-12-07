package com.projet.philosopher.token;

import com.projet.philosopher.common.PhilosopherState;
import com.projet.philosopher.events.ProtocolEvents;
import com.projet.philosopher.token.message.ProtocolView;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;
import com.projet.philosopher.token.network.ProtocolPeers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.projet.philosopher.common.PhilosopherState.AVOIR_FAIM;
import static com.projet.philosopher.common.PhilosopherState.MANGER;
import static com.projet.philosopher.common.PhilosopherState.PENSER;

/**
 * Cœur du protocole à jetons (CONTRACT.md section 5). Java pur : aucun Spring, aucun HTTP, aucun Kafka.
 * On le teste avec JUnit seul, en branchant un faux réseau (voir les tests).
 *
 * Toutes les méthodes publiques sont synchronized (sauf finishMeal, qui prend le verrou en deux fois) :
 * les messages HTTP arrivent sur plusieurs threads. Les envois (ProtocolPeers) et emit (ProtocolEvents) sont
 * non bloquants, donc appelés sous verrou ; seul awaitDelivered bloque, et il est appelé hors verrou.
 */
public final class TokenProtocol {

    /** Priorité : plus petit (ts, philoId) d'abord. */
    private static final Comparator<RequestMessage> PRIORITY =
            Comparator.comparingLong(RequestMessage::ts).thenComparingInt(RequestMessage::from);

    private final int me;      // philoId, de 1 à n
    private final int n;
    private final ProtocolPeers peers;
    private final ProtocolEvents events;
    private final Consumer<String> trace;

    private long clock;
    private long gen;                                        // génération du dernier RESET (CONTRACT.md 5.10)
    private PhilosopherState state = PENSER;
    private RequestMessage myReq;                            // ma demande en cours, ts figé
    private final boolean[] held;                            // held[f] : je détiens le jeton de f
    private final long[] epoch;                              // epoch[f] : nombre de transferts vus pour f
    private final Map<Integer, RequestMessage> known = new HashMap<>();   // demandes en attente, par auteur
    private final Map<Integer, Long> lastDone = new HashMap<>();          // dernière demande terminée, par auteur

    public TokenProtocol(int philoId, int count, ProtocolPeers peers, ProtocolEvents events, Consumer<String> trace) {
        if (count < 2) {
            throw new IllegalArgumentException("il faut au moins 2 philosophes");
        }
        if (philoId < 1 || philoId > count) {
            throw new IllegalArgumentException("philoId hors limites : " + philoId);
        }
        this.me = philoId;
        this.n = count;
        this.peers = peers;
        this.events = events;
        this.trace = trace == null ? s -> { } : trace;
        this.held = new boolean[count];
        this.epoch = new long[count];
        initTokens();
    }

    public TokenProtocol(int philoId, int count, ProtocolPeers peers, ProtocolEvents events) {
        this(philoId, count, peers, events, null);
    }

    /** Au départ, le philosophe p détient le jeton de la fourchette p-1. */
    private void initTokens() {
        java.util.Arrays.fill(held, false);
        java.util.Arrays.fill(epoch, 0L);
        held[me - 1] = true;
    }

    // ------------------------------------------------------------------ côté philosophe (boucle penser/manger)

    /** Les deux fourchettes qui entourent ce philosophe : {(p-2) mod n, p-1}. */
    public List<Integer> wantedForks() {
        return List.of(Math.floorMod(me - 2, n), me - 1);
    }

    /** Fin de la réflexion : diffuse la demande et attend les jetons. */
    public synchronized void becomeHungry() {
        if (state != PENSER) {
            throw new IllegalStateException("impossible d'avoir faim depuis l'état " + state);
        }
        clock++;
        state = AVOIR_FAIM;
        myReq = new RequestMessage(me, clock, wantedForks(), gen);   // ts figé jusqu'à la fin du repas
        known.put(me, myReq);
        events.emit("HUNGRY", clock, List.of());
        trace("event=REQUEST_BROADCAST ts=" + myReq.ts() + " forks=" + myReq.forks());
        broadcastRequest();
        evaluate();
    }

    /**
     * Fin du repas : publie DONE, attend que Kafka l'ait reçu, puis libère, prévient tout le monde et cède les
     * jetons aux demandeurs en attente.
     *
     * Pourquoi attendre Kafka : le DONE et le EATING du voisin partent sur deux partitions différentes. Si le
     * jeton arrivait au voisin avant que mon DONE soit dans Kafka, le moniteur pourrait lire son EATING avant
     * mon DONE et compter une fausse violation. L'attente se fait HORS du verrou : pendant ce temps, les
     * messages des autres philosophes continuent d'être traités (je garde mes jetons, puisque je mange encore).
     */
    public void finishMeal() {
        long genAtDone;
        synchronized (this) {
            if (state != MANGER) {
                throw new IllegalStateException("finishMeal() hors de l'état MANGER : " + state);
            }
            clock++;
            events.emit("DONE", clock, List.of());
            genAtDone = gen;
        }
        events.awaitDelivered();
        release(genAtDone);
    }

    private synchronized void release(long genAtDone) {
        if (state != MANGER || gen != genAtDone) {
            return;   // RESET pendant l'attente : les jetons sont déjà remis à leur place
        }
        state = PENSER;
        RequestMessage finished = myReq;
        lastDone.put(me, finished.ts());
        known.remove(me);
        myReq = null;
        clock++;
        ReleaseMessage release = new ReleaseMessage(me, finished.ts(), clock, gen);
        for (int q = 1; q <= n; q++) {
            if (q != me) {
                peers.sendRelease(q, release);
            }
        }
        evaluate();
    }

    /** Retransmission de la demande (appelée toutes les 2 s). Idempotent chez les récepteurs. */
    public synchronized void retransmitRequest() {
        if (state == AVOIR_FAIM) {
            broadcastRequest();
        }
    }

    /** Attend que ce philosophe mange. Vrai s'il mange, faux si le délai est dépassé ou après un RESET. */
    public synchronized boolean awaitEating(long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (state == AVOIR_FAIM) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) {
                break;
            }
            wait(left);
        }
        return state == MANGER;
    }

    /** RESET sans changer de génération (tests, ancien format de commande). */
    public synchronized void reset() {
        reset(gen);
    }

    /**
     * RESET (CONTRACT.md 2.2) : horloge à 0, jetons remis à leur place de départ, tout oublié.
     * newGen : génération fixée par le moniteur ; les messages des générations précédentes seront ignorés.
     */
    public synchronized void reset(long newGen) {
        gen = newGen;
        clock = 0;
        state = PENSER;
        myReq = null;
        known.clear();
        lastDone.clear();
        initTokens();
        notifyAll();
        trace("event=RESET gen=" + gen);
    }

    public synchronized long generation() {
        return gen;
    }

    public synchronized PhilosopherState state() {
        return state;
    }

    public synchronized ProtocolView view() {
        List<Integer> tokens = new ArrayList<>();
        for (int f = 0; f < n; f++) {
            if (held[f]) {
                tokens.add(f);
            }
        }
        List<Long> epochs = new ArrayList<>();
        for (long e : epoch) {
            epochs.add(e);
        }
        List<RequestMessage> pending = new ArrayList<>(known.values());
        pending.sort(PRIORITY);
        return new ProtocolView(me, clock, state, myReq, tokens, epochs, pending);
    }

    // ------------------------------------------------------------------ côté réseau (routes /protocol/*)

    public synchronized void onRequest(RequestMessage m) {
        checkRequest(m);
        if (stale("REQUEST", m.from(), m.gen())) {
            return;
        }
        clock = Math.max(clock, m.ts()) + 1;
        if (m.ts() <= lastDone.getOrDefault(m.from(), 0L)) {
            trace("event=REQUEST_IGNORED reason=termine from=" + m.from() + " ts=" + m.ts());
            return;
        }
        RequestMessage old = known.get(m.from());
        if (old != null && old.ts() >= m.ts()) {
            trace("event=REQUEST_IGNORED reason=doublon from=" + m.from() + " ts=" + m.ts());
            return;
        }
        known.put(m.from(), m);   // remplace une demande plus ancienne du même philosophe
        trace("event=REQUEST_RECEIVED from=" + m.from() + " ts=" + m.ts() + " forks=" + m.forks());
        evaluate();
    }

    public synchronized void onToken(TokenMessage m) {
        if (m.from() < 1 || m.from() > n || m.from() == me) {
            throw new IllegalArgumentException("from invalide : " + m.from());
        }
        if (m.forkId() < 0 || m.forkId() >= n) {
            throw new IllegalArgumentException("forkId invalide : " + m.forkId());
        }
        if (m.epoch() < 1 || m.ts() < 1) {
            throw new IllegalArgumentException("epoch et ts doivent être >= 1");
        }
        if (stale("TOKEN", m.from(), m.gen())) {
            return;
        }
        clock = Math.max(clock, m.ts()) + 1;
        if (m.epoch() <= epoch[m.forkId()]) {
            trace("event=TOKEN_IGNORED reason=doublon fork=" + m.forkId() + " epoch=" + m.epoch());
            return;
        }
        held[m.forkId()] = true;
        epoch[m.forkId()] = m.epoch();
        trace("event=TOKEN_RECEIVED fork=" + m.forkId() + " from=" + m.from() + " epoch=" + m.epoch());
        if (state == PENSER && lastDone.containsKey(me)) {
            // On m'envoie un jeton alors que je ne demande rien : mon ancienne demande traîne chez l'expéditeur
            // (release perdue). On la lui annonce terminée, sinon deux "fantômes" pourraient se renvoyer le jeton sans fin.
            clock++;
            peers.sendRelease(m.from(), new ReleaseMessage(me, lastDone.get(me), clock, gen));
        }
        evaluate();
    }

    public synchronized void onRelease(ReleaseMessage m) {
        if (m.from() < 1 || m.from() > n || m.from() == me) {
            throw new IllegalArgumentException("from invalide : " + m.from());
        }
        if (m.reqTs() < 1 || m.ts() < 1) {
            throw new IllegalArgumentException("reqTs et ts doivent être >= 1");
        }
        if (stale("RELEASE", m.from(), m.gen())) {
            return;
        }
        clock = Math.max(clock, m.ts()) + 1;
        lastDone.merge(m.from(), m.reqTs(), Math::max);
        RequestMessage r = known.get(m.from());
        if (r != null && r.ts() <= m.reqTs()) {
            known.remove(m.from());
        }
        trace("event=RELEASE_RECEIVED from=" + m.from() + " reqTs=" + m.reqTs());
        evaluate();
    }

    // ------------------------------------------------------------------ règle de cession (CONTRACT.md 5.2 et 5.5)

    /**
     * Pour chaque jeton que je détiens (hors repas) : le donner à l'auteur de la plus petite demande en attente
     * qui contient cette fourchette, sauf si c'est moi. Puis manger si j'ai les deux jetons.
     */
    private void evaluate() {
        if (state == MANGER) {
            return;   // on ne coupe jamais un repas
        }
        for (int f = 0; f < n; f++) {
            if (!held[f]) {
                continue;
            }
            RequestMessage best = bestRequestFor(f);
            if (best != null && best.from() != me) {
                cede(f, best.from());   // même si j'ai faim : je perds l'arbitrage, ma demande reste connue de tous
            }
        }
        if (state == AVOIR_FAIM && holdsAll(myReq.forks())) {
            state = MANGER;
            clock++;
            events.emit("EATING", clock, myReq.forks());
            notifyAll();
        }
    }

    private RequestMessage bestRequestFor(int f) {
        RequestMessage best = null;
        for (RequestMessage r : known.values()) {
            if (r.forks().contains(f) && (best == null || PRIORITY.compare(r, best) < 0)) {
                best = r;
            }
        }
        return best;
    }

    private boolean holdsAll(List<Integer> forks) {
        for (int f : forks) {
            if (!held[f]) {
                return false;
            }
        }
        return true;
    }

    private void cede(int f, int to) {
        held[f] = false;
        epoch[f]++;
        clock++;
        trace("event=TOKEN_SENT fork=" + f + " to=" + to + " epoch=" + epoch[f]);
        peers.sendToken(to, new TokenMessage(me, f, epoch[f], clock, gen));
    }

    private void broadcastRequest() {
        for (int q = 1; q <= n; q++) {
            if (q != me) {
                peers.sendRequest(q, myReq);
            }
        }
    }

    /**
     * Filtre de génération (CONTRACT.md 5.10), appliqué avant toute modification de l'état ou de l'horloge.
     * Vrai si le message date d'avant mon dernier RESET : on l'ignore (réponse 202, l'expéditeur arrête d'insister).
     * Message d'une génération plus récente : GenerationAheadException (409), il sera renvoyé plus tard.
     */
    private boolean stale(String kind, int from, long messageGen) {
        if (messageGen < gen) {
            trace("event=" + kind + "_IGNORED reason=ancienne_generation from=" + from + " gen=" + messageGen);
            return true;
        }
        if (messageGen > gen) {
            trace("event=" + kind + "_REFUSED reason=generation_en_avance from=" + from + " gen=" + messageGen);
            throw new GenerationAheadException(messageGen, gen);
        }
        return false;
    }

    private void checkRequest(RequestMessage m) {
        if (m.from() < 1 || m.from() > n || m.from() == me) {
            throw new IllegalArgumentException("from invalide : " + m.from());
        }
        if (m.ts() < 1) {
            throw new IllegalArgumentException("ts doit être >= 1");
        }
        List<Integer> forks = m.forks();
        if (forks == null || forks.size() != 2 || forks.get(0) == null || forks.get(1) == null
                || forks.get(0).equals(forks.get(1))) {
            throw new IllegalArgumentException("forks doit contenir deux fourchettes différentes");
        }
        for (int f : forks) {
            if (f < 0 || f >= n) {
                throw new IllegalArgumentException("fourchette hors limites : " + f);
            }
        }
    }

    private void trace(String message) {
        trace.accept("clock=" + clock + " " + message);
    }
}
