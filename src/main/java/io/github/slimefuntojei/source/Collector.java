// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Statistics and the first problems of one collection run. */
public final class Collector {
    private final Map<String, Integer> stats = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();

    public void count(String key) {
        stats.merge(key, 1, Integer::sum);
    }

    public void count(String key, int n) {
        stats.merge(key, n, Integer::sum);
    }

    public void problem(String p) {
        count("problems");
        if (problems.size() < 40) problems.add(p);
    }

    public Map<String, Integer> stats() {
        return stats;
    }

    public List<String> problems() {
        return problems;
    }
}
