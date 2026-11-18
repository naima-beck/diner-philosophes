package com.projet.monitor.messaging;

import com.projet.monitor.model.Command;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CommandPublisherTest {

    @Test
    @SuppressWarnings("unchecked")
    void publish_envoieLeJsonDuContratSurLeBonTopicAvecLaCleAll() {
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(new CompletableFuture<>());

        new CommandPublisher(kafka).publish(Command.START);

        verify(kafka).send("philosopher-commands", "all", "{\"command\":\"START\"}");
    }

    @Test
    void json_estConformeAuContrat() {
        assertEquals("{\"command\":\"RESET\"}", Command.RESET.toJson());
    }
}
