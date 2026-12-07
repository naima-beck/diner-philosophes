package com.projet.philosopher.masterworker.degrees;

import java.util.List;

public record GraphComputeRequest(List<String> nodes, List<List<String>> edges) {}