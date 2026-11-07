package com.projet.monitor.model;

/** Un philosophe tel qu'il est envoyé au dashboard. state : PENSER, AVOIR_FAIM ou MANGER. */
public record PhilosopherView(int id, String name, String state, int clock, String avatar) {
}
