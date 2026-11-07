package com.projet.monitor.web;

import com.projet.monitor.messaging.CommandPublisher;
import com.projet.monitor.model.Command;
import com.projet.monitor.service.MonitorService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** POST /api/command/start | stop | reset (CONTRACT.md, section 3). Répond 202 : la commande est partie, pas encore exécutée. */
@RestController
@RequestMapping("/api/command")
public class CommandController {

    private final CommandPublisher publisher;
    private final MonitorService monitorService;

    public CommandController(CommandPublisher publisher, MonitorService monitorService) {
        this.publisher = publisher;
        this.monitorService = monitorService;
    }

    @PostMapping("/start")
    public ResponseEntity<Map<String, String>> start() {
        return send(Command.START);
    }

    @PostMapping("/stop")
    public ResponseEntity<Map<String, String>> stop() {
        return send(Command.STOP);
    }

    @PostMapping("/reset")
    public ResponseEntity<Map<String, String>> reset() {
        monitorService.reset(); // vide l'historique du moniteur et prévient les navigateurs
        return send(Command.RESET);
    }

    private ResponseEntity<Map<String, String>> send(Command command) {
        publisher.publish(command);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("command", command.name()));
    }
}
