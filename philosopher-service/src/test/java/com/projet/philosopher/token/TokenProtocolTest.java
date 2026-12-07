package com.projet.philosopher.token;

import com.projet.philosopher.token.message.ProtocolView;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.projet.philosopher.common.PhilosopherState.AVOIR_FAIM;
import static com.projet.philosopher.common.PhilosopherState.MANGER;
import static com.projet.philosopher.common.PhilosopherState.PENSER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests unitaires du protocole (CONTRACT.md 5.9). Un seul thread, faux réseau. */
class TokenProtocolTest {

    @Test
    void auDepartChaquePhilosopheDetientLeJetonDeSaFourchette() {
        SimNetwork net = new SimNetwork(5);
        for (int p = 1; p <= 5; p++) {
            assertEquals(List.of(p - 1), net.philo[p].view().tokens());
        }
    }

    @Test
    void fourchettesVouluesAutourDuPhilosophe() {
        SimNetwork net = new SimNetwork(5);
        assertEquals(List.of(4, 0), net.philo[1].wantedForks());
        assertEquals(List.of(0, 1), net.philo[2].wantedForks());
        assertEquals(List.of(3, 4), net.philo[5].wantedForks());
    }

    @Test
    void avoirFaimDiffuseLaDemandeATousLesAutres() {
        SimNetwork net = new SimNetwork(5);
        net.philo[2].becomeHungry();
        assertEquals(AVOIR_FAIM, net.philo[2].state());
        assertEquals(4, net.pending.stream().filter(m -> m.kind().equals("request")).count());
    }

    @Test
    void demandeRecueDeuxFoisNeChangeRien() {
        SimNetwork net = new SimNetwork(5);
        RequestMessage r = new RequestMessage(3, 7, List.of(1, 2));
        net.philo[4].onRequest(r);
        ProtocolView apres1 = net.philo[4].view();
        net.philo[4].onRequest(r);
        assertEquals(apres1.known(), net.philo[4].view().known());
        assertEquals(1, net.philo[4].view().known().size());
    }

    @Test
    void demandeEnRetardApresLeReleaseEstIgnoree() {
        SimNetwork net = new SimNetwork(5);
        net.philo[4].onRelease(new ReleaseMessage(3, 7, 9));
        net.philo[4].onRequest(new RequestMessage(3, 7, List.of(1, 2)));
        assertTrue(net.philo[4].view().known().isEmpty());
    }

    @Test
    void philosopheQuiPenseCedeImmediatementSonJeton() {
        SimNetwork net = new SimNetwork(5);
        // P1 détient F0. P2 (veut {0,1}) le demande : P1 pense, il cède tout de suite.
        net.philo[1].onRequest(new RequestMessage(2, 1, List.of(0, 1)));
        assertFalse(net.holds(1, 0));
        assertEquals(1, net.pending.size());
        assertEquals("token", net.pending.get(0).kind());
        assertEquals(2, net.pending.get(0).to());
    }

    @Test
    void philosopheQuiMangeGardeSonJetonPuLeCedeALaFin() {
        SimNetwork net = new SimNetwork(5);
        net.philo[1].becomeHungry();            // veut {4,0}
        net.deliverAll();                       // P5 cède F4 : P1 mange
        assertEquals(MANGER, net.philo[1].state());
        net.philo[1].onRequest(new RequestMessage(2, 5, List.of(0, 1)));
        assertTrue(net.holds(1, 0));            // ne coupe pas le repas
        net.philo[1].finishMeal();
        assertFalse(net.holds(1, 0));           // cédé à P2
        assertTrue(net.pending.stream().anyMatch(m -> m.kind().equals("token") && m.to() == 2));
    }

    @Test
    void egaliteDeTimestampLePlusPetitPhiloIdGagne() {
        SimNetwork net = new SimNetwork(5);
        net.philo[1].becomeHungry();            // ts = 1
        net.philo[2].becomeHungry();            // ts = 1
        net.deliverAll();
        assertEquals(MANGER, net.philo[1].state());
        assertEquals(AVOIR_FAIM, net.philo[2].state());
    }

    @Test
    void jetonRecuDeuxFoisEstIgnore() {
        SimNetwork net = new SimNetwork(5);
        TokenMessage t = new TokenMessage(3, 2, 1, 4);
        net.philo[1].onToken(t);
        assertTrue(net.holds(1, 2));
        net.philo[1].onRequest(new RequestMessage(5, 9, List.of(2, 3)));   // P1 cède F2 (epoch 2)
        assertFalse(net.holds(1, 2));
        net.philo[1].onToken(t);                                           // doublon en retard
        assertFalse(net.holds(1, 2));
    }

    @Test
    void messagesInvalidesSontRefuses() {
        SimNetwork net = new SimNetwork(5);
        assertThrows(IllegalArgumentException.class, () -> net.philo[1].onRequest(new RequestMessage(9, 1, List.of(0, 1))));
        assertThrows(IllegalArgumentException.class, () -> net.philo[1].onRequest(new RequestMessage(2, 1, List.of(0, 0))));
        assertThrows(IllegalArgumentException.class, () -> net.philo[1].onRequest(new RequestMessage(2, 1, null)));
        assertThrows(IllegalArgumentException.class, () -> net.philo[1].onToken(new TokenMessage(2, 7, 1, 1)));
        assertThrows(IllegalStateException.class, () -> net.philo[1].finishMeal());
    }

    @Test
    void resetRemetLesJetonsEnPlaceEtPenser() {
        SimNetwork net = new SimNetwork(5);
        net.philo[1].becomeHungry();
        net.deliverAll();
        net.philo[1].reset();
        assertEquals(PENSER, net.philo[1].state());
        assertEquals(0, net.philo[1].view().clock());
        assertEquals(List.of(0), net.philo[1].view().tokens());
    }

    /** CONTRACT.md 5.8 : conflit à 2 pour F0. */
    @Test
    void exempleConflitADeux() {
        SimNetwork net = new SimNetwork(5);
        net.philo[1].becomeHungry();
        net.philo[2].becomeHungry();
        net.deliverAll();
        assertEquals(MANGER, net.philo[1].state());       // P1 a la priorité
        assertEquals(AVOIR_FAIM, net.philo[2].state());
        net.philo[1].finishMeal();
        net.deliverAll();
        assertEquals(MANGER, net.philo[2].state());       // F0 lui est passée
        net.philo[2].finishMeal();
        net.deliverAll();
        assertEquals(List.of("1:HUNGRY", "2:HUNGRY", "1:EATING", "1:DONE", "2:EATING", "2:DONE"), net.events);
    }

    /** CONTRACT.md 5.8 : 3 philosophes, chacun tient sa fourchette (le cas d'interblocage classique). */
    @Test
    void exempleTroisPhilosophesSansInterblocage() {
        SimNetwork net = new SimNetwork(3);
        net.philo[1].becomeHungry();
        net.philo[2].becomeHungry();
        net.philo[3].becomeHungry();
        net.deliverAll();
        assertEquals(MANGER, net.philo[1].state());       // P3 a cédé F2 à P1 alors qu'il avait faim
        assertEquals(AVOIR_FAIM, net.philo[2].state());
        assertEquals(AVOIR_FAIM, net.philo[3].state());
        net.philo[1].finishMeal();
        net.deliverAll();
        assertEquals(MANGER, net.philo[2].state());
        net.philo[2].finishMeal();
        net.deliverAll();
        assertEquals(MANGER, net.philo[3].state());
        net.philo[3].finishMeal();
        net.deliverAll();
        assertEquals(List.of("1:HUNGRY", "2:HUNGRY", "3:HUNGRY", "1:EATING", "1:DONE", "2:EATING", "2:DONE", "3:EATING", "3:DONE"),
                net.events);
    }
}
