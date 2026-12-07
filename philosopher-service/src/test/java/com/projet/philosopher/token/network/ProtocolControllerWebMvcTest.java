package com.projet.philosopher.token.network;

import com.projet.philosopher.common.PhilosopherState;
import com.projet.philosopher.token.GenerationAheadException;
import com.projet.philosopher.token.TokenProtocol;
import com.projet.philosopher.token.message.ProtocolView;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * §4.1 : les routes /protocol/* (CONTRACT.md 5.4) avec la vraie couche web Spring (JSON, codes HTTP),
 * le protocole étant simulé par Mockito. Vérifie le format des messages et les codes 202, 400, 409.
 */
@WebMvcTest(controllers = ProtocolController.class)
class ProtocolControllerWebMvcTest {

    @Autowired
    MockMvc mvc;
    @MockBean
    TokenProtocol protocol;

    @Test
    void demande_202_etTransmiseAuProtocoleAvecSaGeneration() throws Exception {
        mvc.perform(post("/protocol/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":2,\"ts\":7,\"forks\":[0,1],\"gen\":3}"))
                .andExpect(status().isAccepted());
        verify(protocol).onRequest(new RequestMessage(2, 7, List.of(0, 1), 3));
    }

    @Test
    void ancienFormatSansGen_vautGeneration0() throws Exception {
        mvc.perform(post("/protocol/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":2,\"forkId\":1,\"epoch\":4,\"ts\":9}"))
                .andExpect(status().isAccepted());
        verify(protocol).onToken(new TokenMessage(2, 1, 4, 9, 0));
    }

    @Test
    void release_202() throws Exception {
        mvc.perform(post("/protocol/release").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":3,\"reqTs\":5,\"ts\":8,\"gen\":0}"))
                .andExpect(status().isAccepted());
        verify(protocol).onRelease(new ReleaseMessage(3, 5, 8, 0));
    }

    @Test
    void messageRefuseParLeProtocole_400AvecLaRaison() throws Exception {
        doThrow(new IllegalArgumentException("forkId invalide : 9")).when(protocol).onToken(any());
        mvc.perform(post("/protocol/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":2,\"forkId\":9,\"epoch\":1,\"ts\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("forkId invalide : 9"));
    }

    @Test
    void generationEnAvance_409_lExpediteurReessaiera() throws Exception {
        doThrow(new GenerationAheadException(4, 3)).when(protocol).onRequest(any());
        mvc.perform(post("/protocol/request").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"from\":2,\"ts\":7,\"forks\":[0,1],\"gen\":4}"))
                .andExpect(status().isConflict());
    }

    @Test
    void jsonIllisible_400_sansToucherAuProtocole() throws Exception {
        mvc.perform(post("/protocol/request").contentType(MediaType.APPLICATION_JSON).content("{pas du json"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(protocol);
    }

    @Test
    void etat_renvoieLaVueDuProtocoleEnJson() throws Exception {
        when(protocol.view()).thenReturn(new ProtocolView(1, 12, PhilosopherState.AVOIR_FAIM,
                new RequestMessage(1, 11, List.of(4, 0), 0), List.of(0), List.of(0L, 0L, 0L, 0L, 0L), List.of()));
        mvc.perform(get("/protocol/state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.philoId").value(1))
                .andExpect(jsonPath("$.state").value("AVOIR_FAIM"))
                .andExpect(jsonPath("$.myReq.forks[0]").value(4))
                .andExpect(jsonPath("$.tokens[0]").value(0));
    }
}
