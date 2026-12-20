/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.core.forceManager;

import java.util.List;

public record Force(
		long id,
		String acronym,
		String name,
		String mapColor,
		int memberCount,
		String inviteInfo,
		long freezeUntilEpochSeconds,
		List<ForceDelegate> delegates,
		List<String> tags,
		List<String> territories) {

	public Force {
		delegates = List.copyOf(delegates);
		tags = List.copyOf(tags);
		territories = List.copyOf(territories);
	}

	public String getLeaderDiscordId() {
		return delegates.stream().filter(ForceDelegate::leader).map(ForceDelegate::discordId).findFirst().orElse(null);
	}
}
