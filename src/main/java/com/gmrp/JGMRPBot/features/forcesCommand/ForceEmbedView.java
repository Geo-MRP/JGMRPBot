/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.features.forcesCommand;

import java.awt.Color;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

import com.gmrp.JGMRPBot.core.forceManager.Force;
import com.gmrp.JGMRPBot.core.forceManager.ForceDelegate;
import com.gmrp.JGMRPBot.views.shared.BotEmbedBuilder;

import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

public class ForceEmbedView {

	public MessageEmbed formatForceList(List<Force> forces) {
		StringBuilder description = new StringBuilder();
		for (Force force : forces) {
			String line = "**" + force.acronym() + "** — " + force.name() + " (`" + force.mapColor() + "`)\n";
			if (description.length() + line.length() > 4000) {
				description.append(
						"\nList truncated. Use `/forces view force-acronym:<acronym>` for a force's full details.");
				break;
			}
			description.append(line);
		}
		return BotEmbedBuilder.create().setTitle("Recognized GMRP Forces").setDescription(description.toString())
				.build();
	}

	public MessageEmbed formatForceDetails(Force force) {
		EmbedBuilder embed = BotEmbedBuilder.create().setTitle(force.name() + " [" + force.acronym() + "]");
		try {
			embed.setColor(Color.decode(force.mapColor()));
		} catch (NumberFormatException ignored) {
			// Stored colors are validated on write; keep the shared default for legacy
			// invalid rows.
		}
		embed.addField("Map color", force.mapColor(), true);
		embed.addField("Leader", mention(force.getLeaderDiscordId()), true);
		embed.addField("Member count", Integer.toString(force.memberCount()), true);
		embed.addField("Freeze", freezeStatus(force.freezeUntilEpochSeconds()), true);
		List<String> delegates = force.delegates().stream().filter(delegate -> !delegate.leader())
				.map(ForceDelegate::discordId).map(ForceEmbedView::mention).toList();
		embed.addField("Delegates", asList(delegates), false);
		embed.addField("Invite information", asField(force.inviteInfo()), false);
		embed.addField("Tags", asList(force.tags()), false);
		embed.addField("Territories", asList(force.territories()), false);
		return embed.build();
	}

	private static String mention(String discordId) {
		return discordId == null ? "Not recorded" : "<@" + discordId + ">";
	}

	private static String asList(List<String> values) {
		if (values.isEmpty()) {
			return "None recorded";
		}
		return truncate(values.stream().collect(Collectors.joining(", ")));
	}

	private static String asField(String value) {
		return truncate(value);
	}

	private static String truncate(String value) {
		return value.length() > 1000 ? value.substring(0, 997) + "..." : value;
	}

	private static String freezeStatus(long freezeUntilEpochSeconds) {
		if (freezeUntilEpochSeconds <= Instant.now().getEpochSecond()) {
			return "No";
		}
		return "Until <t:" + freezeUntilEpochSeconds + ":d>";
	}
}
