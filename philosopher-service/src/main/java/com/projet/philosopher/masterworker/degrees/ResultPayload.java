package com.projet.philosopher.masterworker.degrees;

import java.util.Map;

public record ResultPayload(String taskId, Map<String, Integer> degrees) {}