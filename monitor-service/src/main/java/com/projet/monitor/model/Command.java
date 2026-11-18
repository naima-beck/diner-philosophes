package com.projet.monitor.model;

/** Les trois commandes du contrat (CONTRACT.md, section 2.2). */
public enum Command {
    START, STOP, RESET;

    /** JSON envoyé sur Kafka : {"command":"START"} */
    public String toJson() {
        return "{\"command\":\"" + name() + "\"}";
    }

    /** JSON d'un RESET avec sa génération (CONTRACT.md 5.10) : {"command":"RESET","gen":1731954000000} */
    public String toJson(long gen) {
        return "{\"command\":\"" + name() + "\",\"gen\":" + gen + "}";
    }
}
