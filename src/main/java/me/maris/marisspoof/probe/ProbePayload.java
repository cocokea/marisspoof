package me.maris.marisspoof.probe;

import java.util.List;
import me.maris.marisspoof.config.ModKeyDefinition;

public record ProbePayload(List<ModKeyDefinition> definitions) {
}
