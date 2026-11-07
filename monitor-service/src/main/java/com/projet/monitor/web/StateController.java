package com.projet.monitor.web;

import com.projet.monitor.model.HistoryEntry;
import com.projet.monitor.model.Snapshot;
import com.projet.monitor.service.MonitorService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Deux routes de consultation :
 *  - GET /api/historique : le journal d'événements (CONTRACT.md, section 3)
 *  - GET /api/snapshot   : toute la photo de l'état, pratique pour vérifier dans le navigateur
 *                          (route de mise au point, pas dans le contrat)
 */
@RestController
@RequestMapping("/api")
public class StateController {

    private final MonitorService monitorService;

    public StateController(MonitorService monitorService) {
        this.monitorService = monitorService;
    }

    @GetMapping("/historique")
    public List<HistoryEntry> historique() {
        return monitorService.history();
    }

    @GetMapping("/snapshot")
    public Snapshot snapshot() {
        return monitorService.snapshot();
    }
}
