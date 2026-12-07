package com.projet.philosopher.supervisor;

import com.projet.philosopher.common.PhilosopherMode;
import com.projet.philosopher.events.KafkaProtocolEvents;
import com.projet.philosopher.zookeeper.ZooKeeperForkClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projet.philosopher.events.KafkaProtocolEvents;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Beans des modes à gestionnaire de fourchettes : supervisor (§2), supervisor-lock (§3.1, §3.2), zookeeper (§3.4).
 * La boucle et les événements sont communs ; le gestionnaire est le superviseur HTTP ou ZooKeeper.
 */
@Configuration
@ConditionalOnExpression(PhilosopherMode.FORK_MANAGER_MODES)
public class SupervisorModeConfig {

    @Bean(destroyMethod = "close")
    public KafkaProtocolEvents supervisorKafkaProtocolEvents(
            @Value("${philo.id:1}") int philoId,
            KafkaTemplate<String, String> kafka,
            ObjectMapper mapper) {
        return new KafkaProtocolEvents(philoId, kafka, mapper);
    }

    @Configuration
    @ConditionalOnExpression(PhilosopherMode.SUPERVISOR_MODES)
    static class HttpSupervisor {
        @Bean
        public SupervisorClient supervisorClient(
                @Value("${supervisor.url:http://supervisor-service:8090}") String supervisorUrl,
                @Value("${philo.id:1}") int philoId) {
            return new HttpSupervisorClient(supervisorUrl, philoId);
        }
    }

    @Configuration
    @ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.ZOOKEEPER)
    static class ZooKeeper {
        /**
         * Session de 20 s : si le philosophe tombe, ses verrous (nœuds éphémères) disparaissent au plus
         * 20 s après. Plus court = fourchettes libérées plus vite, mais risque de perdre la session lors
         * d'une simple pause de la JVM (observé à 10 s sur une machine saturée, voir ZooKeeperForkClient).
         */
        @Bean(initMethod = "start", destroyMethod = "close")
        public CuratorFramework curator(@Value("${zookeeper.connect:zookeeper:2181}") String connect) {
            return CuratorFrameworkFactory.newClient(connect, 20_000, 5_000, new ExponentialBackoffRetry(500, 5));
        }

        @Bean
        public SupervisorClient zooKeeperForkClient(CuratorFramework curator, @Value("${philo.id:1}") int philoId) {
            return new ZooKeeperForkClient(philoId, curator, 300);
        }
    }
}
