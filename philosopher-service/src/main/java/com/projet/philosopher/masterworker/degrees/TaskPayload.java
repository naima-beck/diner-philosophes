package com.projet.philosopher.masterworker.degrees;

import java.util.List;

public record TaskPayload(
        String taskId,
        int partition,
        List<String> nodes,
        List<List<String>> edges,
        String masterUrl
) {}