package me.maris.marisspoof.engine;

import java.util.List;

public record AnalysisResult(
        List<String> detectedLabels,
        DetectionType type
) {
}