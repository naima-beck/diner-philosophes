package com.projet.monitor.web;

import com.projet.monitor.service.MonitorService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class StreamController {

    private final MonitorService monitorService;

    public StreamController(MonitorService monitorService) {
        this.monitorService = monitorService;
    }

    // Pourquoi produit=TEXT_EVENT_STREAM_VALUE ? C'est ce qui dit au navigateur
    // "Attention, la réponse ne va pas se terminer tout de suite, laisse le tuyau ouvert".
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        // On délègue au MonitorService pour qu'il gère le verrouillage et la synchronisation
        return monitorService.connect();
    }
}