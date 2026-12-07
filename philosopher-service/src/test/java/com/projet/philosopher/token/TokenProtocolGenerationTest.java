package com.projet.philosopher.token;

import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Champ gen et RESET (CONTRACT.md 5.10) : les messages d'avant un RESET ne doivent rien changer. */
class TokenProtocolGenerationTest {

    private static final long G = 1_000L;

    private static void resetAll(SimNetwork net, long gen) {
        for (int p = 1; p <= net.n; p++) {
            net.philo[p].reset(gen);
        }
    }

    @Test
    void lesMessagesEnvoyesPortentLaGenerationDuDernierReset() {
        SimNetwork net = new SimNetwork(5);
        resetAll(net, G);
        net.philo[1].becomeHungry();
        assertEquals(4, net.pending.size());
        for (SimNetwork.Pending m : net.pending) {
            assertEquals(G, ((RequestMessage) m.message()).gen());
        }
    }

    /** Le cas qui justifie gen : sans lui, la fourchette 0 aurait deux jetons après le RESET. */
    @Test
    void jetonEnVolAvantLeResetNeCreePasDeDoubleJeton() {
        SimNetwork net = new SimNetwork(5);
        net.philo[2].becomeHungry();                       // veut F0 et F1
        SimNetwork.Pending request = net.pending.stream()
                .filter(m -> m.to() == 1).findFirst().orElseThrow();
        net.pending.clear();
        net.deliver(request);                              // P1 cède F0 à P2 : le jeton part...
        SimNetwork.Pending token = net.pending.get(0);
        assertEquals("token", token.kind());

        resetAll(net, G);                                  // ... RESET pendant qu'il est en vol
        net.deliver(token);                                // ... et il arrive après

        assertEquals(List.of(0), net.philo[1].view().tokens());   // P1 a retrouvé F0 au RESET
        assertEquals(List.of(1), net.philo[2].view().tokens());   // P2 n'a PAS reçu un second F0
    }

    @Test
    void demandeDAvantLeResetIgnoreeSansToucherAHorloge() {
        SimNetwork net = new SimNetwork(5);
        net.philo[2].becomeHungry();
        SimNetwork.Pending old = net.pending.stream().filter(m -> m.to() == 1).findFirst().orElseThrow();
        resetAll(net, G);

        net.deliver(old);

        assertTrue(net.philo[1].view().known().isEmpty());
        assertEquals(0, net.philo[1].view().clock());
    }

    @Test
    void messageEnAvanceRefusePuisAccepteApresLeReset() {
        SimNetwork net = new SimNetwork(5);
        net.philo[1].reset(G);                             // P1 a reçu le RESET, P2 pas encore
        net.philo[1].becomeHungry();
        SimNetwork.Pending toP2 = net.pending.stream().filter(m -> m.to() == 2).findFirst().orElseThrow();

        assertThrows(GenerationAheadException.class, () -> net.deliver(toP2));   // 409 : sera renvoyé
        assertTrue(net.philo[2].view().known().isEmpty());

        net.philo[2].reset(G);
        net.deliver(toP2);                                 // la retransmission passe
        assertEquals(1, net.philo[2].view().known().size());
    }

    @Test
    void jsonSansGenDonneGeneration0() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        RequestMessage old = mapper.readValue("{\"from\":2,\"ts\":17,\"forks\":[0,1]}", RequestMessage.class);
        assertEquals(0, old.gen());
        TokenMessage token = mapper.readValue("{\"from\":3,\"forkId\":0,\"epoch\":4,\"ts\":21,\"gen\":7}", TokenMessage.class);
        assertEquals(7, token.gen());
        assertTrue(mapper.writeValueAsString(new ReleaseMessage(2, 17, 30, 7)).contains("\"gen\":7"));
    }
}
