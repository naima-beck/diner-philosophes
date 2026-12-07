package com.projet.philosopher.zookeeper;

import com.projet.philosopher.supervisor.SupervisorClient;
import com.projet.philosopher.supervisor.SupervisorPhilosopherLoop;

import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.recipes.locks.InterProcessMutex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * §3.4 : les fourchettes gardées par des verrous distribués ZooKeeper, au lieu du superviseur HTTP.
 *
 * Une fourchette i = un verrou Curator InterProcessMutex sur le nœud /diner/forks/i.
 * Prendre le verrou = créer un nœud éphémère séquentiel sous ce chemin ; le plus petit numéro détient
 * le verrou, les suivants attendent dans l'ordre d'arrivée (verrou équitable : pas de famine sur une fourchette).
 *
 * Pas d'interblocage : les deux fourchettes sont TOUJOURS prises dans le même ordre global, la plus petite
 * d'abord. Une attente circulaire demanderait qu'un philosophe tienne une grande fourchette en attendant une
 * petite, ce qui n'arrive jamais (condition d'attente circulaire de Coffman cassée).
 *
 * Panne : si le philosophe tombe, sa session ZooKeeper expire (sessionTimeout) et ses nœuds éphémères sont
 * supprimés : les fourchettes sont libérées toutes seules. C'est la grande différence avec les jetons, où un
 * jeton détenu par un philosophe tombé est perdu.
 *
 * Même interface que le superviseur HTTP : la boucle du philosophe (SupervisorPhilosopherLoop, comme en mode
 * supervisor-lock) est identique, seul le gestionnaire de fourchettes change.
 *
 * Limite (testée sous charge) : si le philosophe reste figé plus longtemps que sa session (pause de la JVM,
 * machine saturée), ZooKeeper supprime ses nœuds et donne la fourchette à un autre, alors que lui croit encore
 * la tenir : deux philosophes peuvent manger avec la même fourchette. La solution complète est un « jeton de
 * clôture » (fencing token) vérifié par la ressource ; ici la ressource est une fourchette imaginaire, on se
 * contente de le signaler dans les logs (WARN SESSION_PERDUE).
 *
 * InterProcessMutex appartient au thread qui l'a pris : acquire et release sont appelés par le seul thread
 * de la boucle du philosophe.
 */
public class ZooKeeperForkClient implements SupervisorClient {

    private static final Logger log = LoggerFactory.getLogger(ZooKeeperForkClient.class);
    public static final String ROOT = "/diner/forks";

    private final int philoId;
    private final CuratorFramework curator;
    private final long acquireTimeoutMs;
    private final Map<Integer, InterProcessMutex> locks = new HashMap<>();
    private final Set<Integer> held = new HashSet<>();

    /**
     * @param acquireTimeoutMs attente maximale sur un verrou avant de rendre la main à la boucle
     *                         (qui réessaie). Court, pour qu'un RESET soit pris en compte vite.
     */
    public ZooKeeperForkClient(int philoId, CuratorFramework curator, long acquireTimeoutMs) {
        this.philoId = philoId;
        this.curator = curator;
        this.acquireTimeoutMs = acquireTimeoutMs;
        curator.getConnectionStateListenable().addListener((client, state) -> {
            if (!state.isConnected()) {
                synchronized (this) {
                    if (!held.isEmpty()) {
                        log.warn("[philosopher-service] philoId={} event=SESSION_PERDUE etat={} fourchettes={} : verrous peut-être déjà donnés à un autre",
                                philoId, state, held);
                    }
                }
            }
        });
    }

    private synchronized InterProcessMutex lock(int fork) {
        return locks.computeIfAbsent(fork, f -> new InterProcessMutex(curator, ROOT + "/" + f));
    }

    @Override
    public boolean acquire(int fork) {
        synchronized (this) {
            if (held.contains(fork)) return true;
        }
        try {
            if (lock(fork).acquire(acquireTimeoutMs, TimeUnit.MILLISECONDS)) {
                synchronized (this) {
                    held.add(fork);
                }
                return true;
            }
            return false;
        } catch (Exception e) {
            log.warn("[philosopher-service] philoId={} fork={} ZooKeeper indisponible : {}", philoId, fork, e.toString());
            return false;
        }
    }

    /**
     * Les deux fourchettes, la plus petite d'abord. Si la seconde n'est pas libre dans le délai, on GARDE la
     * première et on renvoie false : la boucle rappellera, et seule la seconde sera redemandée. Garder la
     * petite en attendant la grande est sans danger, grâce à l'ordre global.
     */
    @Override
    public boolean acquireBoth(List<Integer> forks) {
        List<Integer> ordered = new ArrayList<>(forks);
        ordered.sort(Integer::compare);
        for (int fork : ordered) {
            if (!acquire(fork)) return false;
        }
        return true;
    }

    @Override
    public void release(int fork) {
        synchronized (this) {
            if (!held.remove(fork)) return;
        }
        try {
            lock(fork).release();
        } catch (Exception e) {
            // Session expirée : le nœud éphémère a déjà disparu, la fourchette est libre de toute façon
            log.warn("[philosopher-service] philoId={} fork={} release ZooKeeper : {}", philoId, fork, e.toString());
        }
    }
}
