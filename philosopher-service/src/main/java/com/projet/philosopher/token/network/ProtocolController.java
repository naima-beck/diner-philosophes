package com.projet.philosopher.token.network;

import com.projet.philosopher.common.PhilosopherMode;
import com.projet.philosopher.token.GenerationAheadException;
import com.projet.philosopher.token.TokenProtocol;
import com.projet.philosopher.token.message.ProtocolView;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;

import com.projet.philosopher.common.PhilosopherMode;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Routes /protocol/* (CONTRACT.md 5.4). Réponse 202 immédiate : le traitement est court et sans appel réseau bloquant. */
@RestController
@RequestMapping("/protocol")
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.TOKEN, matchIfMissing = true)
public class ProtocolController {

    private final TokenProtocol protocol;

    public ProtocolController(TokenProtocol protocol) {
        this.protocol = protocol;
    }

    @PostMapping("/request")
    public ResponseEntity<Void> request(@RequestBody RequestMessage message) {
        protocol.onRequest(message);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/token")
    public ResponseEntity<Void> token(@RequestBody TokenMessage message) {
        protocol.onToken(message);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/release")
    public ResponseEntity<Void> release(@RequestBody ReleaseMessage message) {
        protocol.onRelease(message);
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/state")
    public ProtocolView state() {
        return protocol.view();
    }

    /** Génération en avance : je n'ai pas encore traité le RESET. 409, l'expéditeur réessaiera (CONTRACT.md 5.10). */
    @ExceptionHandler(GenerationAheadException.class)
    public ResponseEntity<Map<String, String>> ahead(GenerationAheadException e) {
        return ResponseEntity.status(409).body(Map.of("error", String.valueOf(e.getMessage())));
    }

    /** Message invalide : 400 (CONTRACT.md section 7). */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalid(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", String.valueOf(e.getMessage())));
    }
}
