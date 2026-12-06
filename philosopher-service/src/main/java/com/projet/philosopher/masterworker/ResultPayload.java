package com.projet.philosopher.masterworker;

import java.util.Map;

public record ResultPayload(String taskId, Map<String, Integer> degrees) {}