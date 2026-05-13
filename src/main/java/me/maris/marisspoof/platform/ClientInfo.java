package me.maris.marisspoof.platform;

import java.util.List;

public record ClientInfo(
        boolean geyserOrFloodgate,
        String brands,
        String version,
        String rawBrand,
        boolean verifiedBedrock,
        boolean claimedBedrock,
        List<String> pluginChannels
) {
}
