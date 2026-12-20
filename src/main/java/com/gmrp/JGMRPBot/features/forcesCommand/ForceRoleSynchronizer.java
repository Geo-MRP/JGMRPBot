/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.features.forcesCommand;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManager;
import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;
import com.gmrp.JGMRPBot.core.forceManager.Force;
import com.gmrp.JGMRPBot.core.forceManager.ForceDelegate;
import com.gmrp.JGMRPBot.core.forceManager.ForceRepository;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the server-wide delegate and leader roles aligned with the force
 * registry.
 */
public class ForceRoleSynchronizer {

	private static final Logger LOGGER = LoggerFactory.getLogger(ForceRoleSynchronizer.class);
	private static final String DELEGATE_ROLE_KEY = "DELEGATE_ROLE_ID";
	private static final String LEADER_ROLE_KEY = "NATION_LEADER_ROLE_ID";

	private final DatabaseManager databaseManager;
	private final ForceRepository forceRepository;

	public ForceRoleSynchronizer(DatabaseManager databaseManager) {
		this.databaseManager = databaseManager;
		this.forceRepository = new ForceRepository(databaseManager);
	}

	public void synchronizeAll(Guild guild) {
		try {
			List<Force> forces = forceRepository.getAllForces();
			Set<String> memberIds = new HashSet<>();
			forces.stream().flatMap(force -> force.delegates().stream()).map(ForceDelegate::discordId)
					.forEach(memberIds::add);
			synchronizeMembers(guild, memberIds, forces);
		} catch (DatabaseManagerException e) {
			LOGGER.error("Could not load force records for startup role synchronization", e);
		}
	}

	public void synchronizeMembers(Guild guild, Collection<String> discordIds) {
		if (discordIds.isEmpty()) {
			return;
		}
		try {
			synchronizeMembers(guild, discordIds, forceRepository.getAllForces());
		} catch (DatabaseManagerException e) {
			LOGGER.error("Could not load force records for role synchronization", e);
		}
	}

	private void synchronizeMembers(Guild guild, Collection<String> discordIds, List<Force> forces) {
		Role delegateRole;
		Role leaderRole;
		try {
			delegateRole = guild.getRoleById(databaseManager.getConfigKey(DELEGATE_ROLE_KEY));
			leaderRole = guild.getRoleById(databaseManager.getConfigKey(LEADER_ROLE_KEY));
		} catch (DatabaseManagerException | IllegalArgumentException e) {
			LOGGER.error("Could not resolve configured delegate and leader roles", e);
			return;
		}
		if (delegateRole == null || leaderRole == null || delegateRole.equals(leaderRole)) {
			LOGGER.error("Delegate and leader role IDs must refer to two distinct roles in guild {}", guild.getId());
			return;
		}

		Member selfMember = guild.getSelfMember();
		if (!selfMember.hasPermission(Permission.MANAGE_ROLES) || !selfMember.canInteract(delegateRole)
				|| !selfMember.canInteract(leaderRole)) {
			LOGGER.error("Bot cannot manage configured delegate and leader roles in guild {}", guild.getId());
			return;
		}

		Set<String> delegateIds = new HashSet<>();
		Set<String> leaderIds = new HashSet<>();
		for (Force force : forces) {
			for (ForceDelegate delegate : force.delegates()) {
				delegateIds.add(delegate.discordId());
				if (delegate.leader()) {
					leaderIds.add(delegate.discordId());
				}
			}
		}

		for (String discordId : new HashSet<>(discordIds)) {
			guild.retrieveMemberById(discordId).queue(
					member -> synchronizeMember(member, delegateRole, leaderRole, delegateIds.contains(discordId),
							leaderIds.contains(discordId)),
					failure -> LOGGER.debug("Member {} is not currently in guild {}; role sync deferred", discordId,
							guild.getId()));
		}
	}

	private void synchronizeMember(Member member, Role delegateRole, Role leaderRole, boolean shouldBeDelegate,
			boolean shouldBeLeader) {
		List<Role> rolesToAdd = new ArrayList<>();
		List<Role> rolesToRemove = new ArrayList<>();
		if (shouldBeDelegate != member.getRoles().contains(delegateRole)) {
			(shouldBeDelegate ? rolesToAdd : rolesToRemove).add(delegateRole);
		}
		if (shouldBeLeader != member.getRoles().contains(leaderRole)) {
			(shouldBeLeader ? rolesToAdd : rolesToRemove).add(leaderRole);
		}
		if (rolesToAdd.isEmpty() && rolesToRemove.isEmpty()) {
			return;
		}

		member.getGuild().modifyMemberRoles(member, rolesToAdd, rolesToRemove).queue(
				ignored -> LOGGER.debug("Synchronized force roles for member {}", member.getId()),
				failure -> LOGGER.error("Failed to synchronize force roles for member {}", member.getId(), failure));
	}
}
