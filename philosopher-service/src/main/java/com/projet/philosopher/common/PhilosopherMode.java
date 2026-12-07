package com.projet.philosopher.common;

import com.projet.philosopher.supervisor.SupervisorPhilosopherLoop;
import com.projet.philosopher.token.TokenProtocolConfig;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Le comportement du philosophe, choisi au démarrage par PHILOSOPHER_MODE (CONTRACT.md §1).
 * Un seul mode est actif à la fois. Chaque mode active ses propres beans avec :
 *
 *   @ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.FREE)
 *
 * (voir protocol/TokenProtocolConfig pour le mode TOKEN). Un mode apporte tout ce dont il a besoin :
 * sa boucle penser / avoir faim / manger, son écoute des commandes START / STOP / RESET, ses routes HTTP.
 */
@Component
public class PhilosopherMode {

    public static final String PROPERTY = "philosopher.mode";

    /** §1 : philosophes gâtés, aucune fourchette partagée. */
    public static final String FREE = "free";
    /** §2 : superviseur naïf, une fourchette à la fois. */
    public static final String SUPERVISOR = "supervisor";
    /** §3.2 : superviseur avec verrou, les deux fourchettes d'un coup (acquire-both). */
    public static final String SUPERVISOR_LOCK = "supervisor-lock";
    /** §3.3 : protocole à jetons entre philosophes (mode par défaut). */
    public static final String TOKEN = "token";
    /** §3.4 : verrou distribué ZooKeeper / Curator. */
    public static final String ZOOKEEPER = "zookeeper";

    /**
     * Condition des beans communs aux modes qui passent par un gestionnaire de fourchettes :
     * supervisor (§2), supervisor-lock (§3.1, §3.2) et zookeeper (§3.4). Ils partagent la même boucle
     * (SupervisorPhilosopherLoop) ; seul le gestionnaire change (superviseur HTTP ou verrous ZooKeeper).
     * {@code @ConditionalOnExpression(PhilosopherMode.FORK_MANAGER_MODES)}.
     */
    public static final String FORK_MANAGER_MODES =
            "'${" + PROPERTY + ":" + TOKEN + "}' == '" + SUPERVISOR + "' or '${" + PROPERTY + ":" + TOKEN + "}' == '" + SUPERVISOR_LOCK
                    + "' or '${" + PROPERTY + ":" + TOKEN + "}' == '" + ZOOKEEPER + "'";

    /** Les deux modes du superviseur HTTP (§2, §3). */
    public static final String SUPERVISOR_MODES =
            "'${" + PROPERTY + ":" + TOKEN + "}' == '" + SUPERVISOR + "' or '${" + PROPERTY + ":" + TOKEN + "}' == '" + SUPERVISOR_LOCK + "'";

    public static final List<String> ALL = List.of(FREE, SUPERVISOR, SUPERVISOR_LOCK, TOKEN, ZOOKEEPER);

    private static final Logger log = LoggerFactory.getLogger(PhilosopherMode.class);

    private final String mode;

    public PhilosopherMode(@Value("${" + PROPERTY + ":" + TOKEN + "}") String mode,
                           @Value("${philo.id:1}") int philoId) {
        this.mode = validate(mode);
        log.info("philoId={} mode={}", philoId, this.mode);
    }

    /** Refuse une valeur inconnue au démarrage : une faute de frappe ne doit pas lancer un philosophe qui ne fait rien. */
    static String validate(String mode) {
        String m = mode == null ? "" : mode.trim().toLowerCase();
        if (!ALL.contains(m)) {
            throw new IllegalArgumentException("PHILOSOPHER_MODE inconnu : '" + mode + "'. Valeurs possibles : " + ALL);
        }
        return m;
    }

    public String value() {
        return mode;
    }
}
