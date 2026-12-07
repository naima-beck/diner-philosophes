package com.projet.monitor.state;

import com.projet.monitor.model.ApplyResult;
import com.projet.monitor.model.ForkView;
import com.projet.monitor.model.HistoryEntry;
import com.projet.monitor.model.PhiloEventMessage;
import com.projet.monitor.model.PhiloEventOut;
import com.projet.monitor.model.PhilosopherInfo;
import com.projet.monitor.model.PhilosopherView;
import com.projet.monitor.model.Snapshot;
import com.projet.monitor.model.Stats;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * La mémoire du moniteur : qui fait quoi, qui tient quelle fourchette.
 *
 * Classe en Java pur (aucun Spring, aucun Kafka) : on peut la tester avec JUnit seul.
 *
 * Les philosophes ne connaissent pas l'état des autres : chacun annonce seulement
 * les fourchettes qu'il détient (heldForks). C'est CE moniteur qui reconstruit
 * l'état global (quelle fourchette est à qui) en recoupant ces annonces.
 *
 * Toutes les méthodes publiques sont synchronized : les messages Kafka et les
 * requêtes HTTP arrivent sur des threads différents.
 */
public final class MonitorState {

    private static final Set<String> EVENTS = Set.of("HUNGRY", "EATING", "DONE");

    private final List<PhilosopherInfo> roster;
    private final Map<Integer, PhilosopherInfo> infoById = new HashMap<>();
    private final int maxHistory;
    /** false en mode « free » (§1) : pas de fourchettes partagées, manger avec 0 fourchette est normal. */
    private final boolean sharedForks;
    /** PHILOSOPHER_MODE en cours, renvoyé dans le snapshot pour le dashboard (null si inconnu). */
    private final String mode;

    private final Map<Integer, String> states = new HashMap<>();
    private final Map<Integer, Integer> clocks = new HashMap<>();
    private final Map<Integer, Set<Integer>> held = new HashMap<>();
    private final Map<Integer, Instant> hungrySince = new HashMap<>();
    private final List<HistoryEntry> history = new ArrayList<>();

    private long seq;
    private int totalMeals;
    private double maxWait;
    private int violations;

    public MonitorState(List<PhilosopherInfo> roster, int maxHistory) {
        this(roster, maxHistory, true);
    }

    /**
     * @param sharedForks true pour tous les modes où les fourchettes sont partagées ;
     *                    false pour le mode « free » (philosophes gâtés, CONTRACT.md §1)
     */
    public MonitorState(List<PhilosopherInfo> roster, int maxHistory, boolean sharedForks) {
        this(roster, maxHistory, sharedForks, null);
    }

    /** @param mode PHILOSOPHER_MODE ; en mode « free », les fourchettes ne sont pas partagées. */
    public MonitorState(List<PhilosopherInfo> roster, int maxHistory, String mode) {
        this(roster, maxHistory, !"free".equalsIgnoreCase(mode.trim()), mode.trim());
    }

    private MonitorState(List<PhilosopherInfo> roster, int maxHistory, boolean sharedForks, String mode) {
        this.roster = List.copyOf(roster);
        this.maxHistory = maxHistory;
        this.sharedForks = sharedForks;
        this.mode = mode;
        for (PhilosopherInfo info : roster) {
            infoById.put(info.id(), info);
        }
        reset();
    }

    /** Remet tout à zéro : tout le monde pense, horloges à 0, fourchettes libres, journal vide. */
    public synchronized void reset() {
        states.clear();
        clocks.clear();
        held.clear();
        hungrySince.clear();
        history.clear();
        seq = 0;
        totalMeals = 0;
        maxWait = 0;
        violations = 0;
        for (PhilosopherInfo info : roster) {
            states.put(info.id(), "PENSER");
            clocks.put(info.id(), 0);
            held.put(info.id(), new TreeSet<>());
        }
    }

    /** Traite un message reçu de Kafka. Ne lance jamais d'exception : un message invalide est simplement rejeté. */
    public synchronized ApplyResult apply(PhiloEventMessage message) {
        if (message == null) {
            return ApplyResult.rejected("message vide");
        }
        if (message.philoId() == null || !infoById.containsKey(message.philoId())) {
            return ApplyResult.rejected("philoId inconnu : " + message.philoId());
        }
        if (message.event() == null || !EVENTS.contains(message.event())) {
            return ApplyResult.rejected("event inconnu : " + message.event());
        }
        if (message.clock() == null) {
            return ApplyResult.rejected("clock manquant");
        }
        if (message.heldForks() == null) {
            return ApplyResult.rejected("heldForks manquant");
        }
        for (Integer fork : message.heldForks()) {
            if (fork == null || fork < 0 || fork >= roster.size()) {
                return ApplyResult.rejected("fourchette hors limites : " + fork);
            }
        }

        Instant timestamp;
        try {
            timestamp = message.timestamp() == null ? Instant.now() : Instant.parse(message.timestamp());
        } catch (DateTimeParseException e) {
            return ApplyResult.rejected("timestamp invalide : " + message.timestamp());
        }
        timestamp = timestamp.truncatedTo(ChronoUnit.MILLIS);

        int id = message.philoId();
        Set<Integer> newHeld = new TreeSet<>(message.heldForks());

        // Contrôle de l'exclusion mutuelle : une fourchette ne peut pas être à deux philosophes
        List<String> problems = new ArrayList<>();
        if (sharedForks && message.event().equals("EATING") && newHeld.size() != 2) {
            problems.add("le philosophe " + id + " mange avec " + newHeld.size() + " fourchette(s) au lieu de 2");
        }
        for (int fork : newHeld) {
            for (Map.Entry<Integer, Set<Integer>> other : held.entrySet()) {
                if (other.getKey() != id && other.getValue().contains(fork)) {
                    problems.add("la fourchette " + fork + " est déclarée par les philosophes " + other.getKey() + " et " + id);
                }
            }
        }

        // Mise à jour de l'état
        states.put(id, switch (message.event()) {
            case "HUNGRY" -> "AVOIR_FAIM";
            case "EATING" -> "MANGER";
            default -> "PENSER";
        });
        clocks.put(id, message.clock());
        held.put(id, newHeld);

        // Statistiques
        switch (message.event()) {
            // Un HUNGRY sans fourchette commence l'attente. En mode supervisor naïf, le 2e HUNGRY porte la
            // 1re fourchette obtenue : l'attente continue, on garde l'heure du premier.
            case "HUNGRY" -> {
                if (newHeld.isEmpty()) {
                    hungrySince.put(id, timestamp);
                } else {
                    hungrySince.putIfAbsent(id, timestamp);
                }
            }
            case "EATING" -> {
                Instant since = hungrySince.remove(id);
                if (since != null) {
                    double waited = Duration.between(since, timestamp).toMillis() / 1000.0;
                    maxWait = Math.max(maxWait, waited);
                }
            }
            default -> totalMeals++;
        }
        violations += problems.size();

        // Journal : seq = ordre d'arrivée ICI (les horloges des philosophes ne sont pas comparables entre elles)
        seq++;
        PhilosopherInfo info = infoById.get(id);
        history.add(new HistoryEntry(seq, id, info.name(), message.event(), message.clock(), info.avatar()));
        if (history.size() > maxHistory) {
            history.remove(0);
        }

        return ApplyResult.accepted(new PhiloEventOut(id, message.event(), message.clock(), timestamp.toString(), forks(), violations), problems);
    }

    /** Photo complète de l'état. */
    public synchronized Snapshot snapshot() {
        List<PhilosopherView> views = new ArrayList<>();
        for (PhilosopherInfo info : roster) {
            views.add(new PhilosopherView(info.id(), info.name(), states.get(info.id()), clocks.get(info.id()), info.avatar()));
        }
        return new Snapshot(views, forks(), List.copyOf(history), new Stats(totalMeals, maxWait, violations), mode);
    }

    /**
     * Reconstruit l'état de chaque fourchette. La fourchette numéro i est entre le
     * philosophe d'index i et celui d'index i+1 (CONTRACT.md, section 1).
     */
    private List<ForkView> forks() {
        List<ForkView> result = new ArrayList<>();
        for (int fork = 0; fork < roster.size(); fork++) {
            Integer holder = null;
            for (PhilosopherInfo info : roster) {
                if (held.get(info.id()).contains(fork)) {
                    holder = info.id();
                    break;
                }
            }
            result.add(new ForkView(fork, holder));
        }
        return result;
    }
}
