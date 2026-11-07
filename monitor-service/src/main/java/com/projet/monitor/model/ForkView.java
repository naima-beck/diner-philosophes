package com.projet.monitor.model;

/** Une fourchette. holder = id du philosophe qui la tient, ou null si elle est libre. */
public record ForkView(int id, Integer holder) {
}
