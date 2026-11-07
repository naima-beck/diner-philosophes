package com.projet.monitor.model;

/** Les trois commandes du contrat (CONTRACT.md, section 2.2). */
public enum Command {
    START, STOP, RESET;

    /** JSON envoyé sur Kafka : {"command":"START"} */
    public String toJson() {
        return "{\"command\":\"" + name() + "\"}";
    }
}
