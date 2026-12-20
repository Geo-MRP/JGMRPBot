/* SPDX-License-Identifier: AGPL-3.0-or-later */

package com.gmrp.JGMRPBot.features.forcesCommand;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.gmrp.JGMRPBot.core.databaseManager.DatabaseManager;
import com.gmrp.JGMRPBot.core.databaseManager.exception.DatabaseManagerException;
import com.gmrp.JGMRPBot.core.forceManager.Force;
import com.gmrp.JGMRPBot.core.forceManager.ForceRepository;
import com.gmrp.JGMRPBot.features.SlashCommandController;

import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandGroupData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

public class ForcesCommandController extends ListenerAdapter implements SlashCommandController {

	private static final Logger LOGGER = LoggerFactory.getLogger(ForcesCommandController.class);
	private static final String CABINET_ROLE = "CABINET_ROLE_ID";
	private static final String CARTOGRAPHER_ROLE = "CARTO_ROLE_ID";
	private static final String DEVELOPER_ROLE = "DEV_ROLE_ID";

	private final DatabaseManager databaseManager;
	private final ForceRepository forceRepository;
	private final ForceRoleSynchronizer roleSynchronizer;
	private final ForceEmbedView view;

	public ForcesCommandController(DatabaseManager databaseManager, ForceEmbedView view,
			ForceRoleSynchronizer roleSynchronizer) {
		this.databaseManager = databaseManager;
		this.forceRepository = new ForceRepository(databaseManager);
		this.roleSynchronizer = roleSynchronizer;
		this.view = view;
	}

	@Override
	public SlashCommandData getCommandSetup() {
		SubcommandGroupData updateGroup = new SubcommandGroupData("update", "Update a recognized force")
				.addSubcommands(updateInfoSetup(), updateColorSetup(), updateLeaderSetup(), updateDelegateSetup(),
						updateMembersSetup(), updateInviteSetup(), updateFreezeSetup(),
						updateTerritorySetup("territory-add", "Add a territory to a force"),
						updateTerritorySetup("territory-remove", "Remove a territory from a force"),
						updateTagSetup("tag-add", "Add a tag to a force"),
						updateTagSetup("tag-remove", "Remove a tag from a force"));
		return Commands.slash("forces", "View and manage recognized GMRP forces")
				.addSubcommands(createSetup(), deleteSetup(), viewSetup())
				.addSubcommandGroups(updateGroup);
	}

	@Override
	public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
		if (!"forces".equalsIgnoreCase(event.getName())) {
			return;
		}
		MDC.put("command", event.getFullCommandName());
		MDC.put("userId", event.getUser().getId());
		MDC.put("guildId", event.getGuild() == null ? "DM" : event.getGuild().getId());
		try {
			if (!isConfiguredGuild(event)) {
				replyPrivate(event, "Force commands are only available in the configured GMRP server.");
				return;
			}
			handleCommand(event);
		} catch (DatabaseManagerException | IllegalArgumentException e) {
			LOGGER.warn("Force command failed: {}", e.getMessage());
			replyPrivate(event, e.getMessage());
		} catch (RuntimeException e) {
			LOGGER.error("Unexpected error while handling force command", e);
			replyPrivate(event, "The force command could not be completed. Please try again later.");
		} finally {
			MDC.clear();
		}
	}

	private void handleCommand(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		String group = event.getSubcommandGroup();
		String subcommand = event.getSubcommandName();
		if (group == null) {
			switch (subcommand) {
				case "create" -> createForce(event);
				case "delete" -> deleteForce(event);
				case "view" -> viewForce(event);
				default -> replyPrivate(event, "Unknown force command.");
			}
			return;
		}
		if ("update".equals(group)) {
			switch (subcommand) {
				case "info" -> updateInfo(event);
				case "color" -> updateColor(event);
				case "leader" -> updateLeader(event);
				case "delegate" -> updateDelegate(event);
				case "members" -> updateMembers(event);
				case "invite" -> updateInvite(event);
				case "freeze" -> updateFreeze(event);
				case "territory-add" -> updateTerritory(event, true);
				case "territory-remove" -> updateTerritory(event, false);
				case "tag-add" -> updateTag(event, true);
				case "tag-remove" -> updateTag(event, false);
				default -> replyPrivate(event, "Unknown force update command.");
			}
		}
	}

	private void createForce(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		requireStaff(event);
		Member leader = event.getOption("force-leader", OptionMapping::getAsMember);
		if (leader == null) {
			throw new DatabaseManagerException("The selected leader must be a member of this server.");
		}
		String inviteInfo = optionString(event, "invite-info");
		int memberCount = event.getOption("members", OptionMapping::getAsInt);
		Force force = forceRepository.createForce(optionString(event, "force-acronym"),
				optionString(event, "force-name"), optionString(event, "map-color"), inviteInfo, memberCount,
				leader.getId());
		roleSynchronizer.synchronizeMembers(event.getGuild(), List.of(leader.getId()));
		replyPrivate(event, "Created **" + force.name() + " [" + force.acronym() + "]** with " + leader.getAsMention()
				+ " as its leader.");
	}

	private void deleteForce(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		requireStaff(event);
		Force force = requireForce(optionString(event, "force"));
		List<String> affectedMembers = force.delegates().stream().map(delegate -> delegate.discordId()).toList();
		forceRepository.deleteForce(force.id());
		roleSynchronizer.synchronizeMembers(event.getGuild(), affectedMembers);
		replyPrivate(event,
				"Deleted **" + force.name() + " [" + force.acronym() + "]** and its delegates, tags, and territories.");
	}

	private void viewForce(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		String acronym = optionalString(event, "force-acronym");
		if (acronym == null) {
			List<Force> forces = forceRepository.getAllForces();
			if (forces.isEmpty()) {
				event.reply("There are no recognized forces yet.").queue();
			} else {
				event.replyEmbeds(view.formatForceList(forces)).queue();
			}
			return;
		}
		Force force = requireForce(acronym);
		event.replyEmbeds(view.formatForceDetails(force)).queue();
	}

	private void updateInfo(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		Force force = resolveForce(event, optionalString(event, "force"));
		String newAcronym = optionalString(event, "new-acronym");
		String newName = optionalString(event, "new-name");
		forceRepository.updateForceInfo(force.id(), newAcronym, newName);
		replyPrivate(event,
				"Updated **" + (newAcronym == null ? force.acronym() : newAcronym.trim().toUpperCase(Locale.ROOT))
						+ "**.");
	}

	private void updateColor(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		Force force = resolveForce(event, optionalString(event, "force"), false, true);
		forceRepository.updateMapColor(force.id(), optionString(event, "map-color"));
		replyPrivate(event, "Updated the map color for **" + force.acronym() + "**.");
	}

	private void updateLeader(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		Force force = resolveForce(event, optionalString(event, "force"), true, false);
		Member newLeader = event.getOption("new-leader", OptionMapping::getAsMember);
		if (newLeader == null) {
			throw new DatabaseManagerException("The selected new leader must be a member of this server.");
		}
		boolean removePrevious = event.getOption("remove-previous-leader", false, OptionMapping::getAsBoolean);
		forceRepository.transferLeadership(force.id(), newLeader.getId(), removePrevious);
		List<String> affectedMembers = new ArrayList<>();
		if (force.getLeaderDiscordId() != null) {
			affectedMembers.add(force.getLeaderDiscordId());
		}
		affectedMembers.add(newLeader.getId());
		roleSynchronizer.synchronizeMembers(event.getGuild(), affectedMembers);
		replyPrivate(event,
				"Transferred leadership of **" + force.acronym() + "** to " + newLeader.getAsMention() + ".");
	}

	private void updateDelegate(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		Force force = resolveForce(event, optionalString(event, "force"));
		Member oldDelegate = event.getOption("old-delegate", OptionMapping::getAsMember);
		Member newDelegate = event.getOption("new-delegate", OptionMapping::getAsMember);
		forceRepository.updateDelegate(force.id(), oldDelegate == null ? null : oldDelegate.getId(),
				newDelegate == null ? null : newDelegate.getId());
		List<String> affectedMembers = new ArrayList<>();
		if (oldDelegate != null) {
			affectedMembers.add(oldDelegate.getId());
		}
		if (newDelegate != null) {
			affectedMembers.add(newDelegate.getId());
		}
		roleSynchronizer.synchronizeMembers(event.getGuild(), affectedMembers);
		replyPrivate(event, "Updated delegates for **" + force.acronym() + "**.");
	}

	private void updateMembers(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		Force force = resolveForce(event, optionalString(event, "force"), true, true);
		int memberCount = event.getOption("member-count", OptionMapping::getAsInt);
		forceRepository.updateMemberCount(force.id(), memberCount);
		replyPrivate(event, "Updated the member count for **" + force.acronym() + "** to " + memberCount + ".");
	}

	private void updateInvite(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		Force force = resolveForce(event, optionalString(event, "force"), false, true);
		forceRepository.updateInviteInfo(force.id(), optionString(event, "invite-info"));
		replyPrivate(event, "Updated the joining information for **" + force.acronym() + "**.");
	}

	private void updateFreeze(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		if (!hasRole(event.getMember(), CABINET_ROLE) && !hasRole(event.getMember(), DEVELOPER_ROLE)) {
			throw new DatabaseManagerException("This command is limited to Cabinet and Developer staff.");
		}
		Force force = requireForce(optionString(event, "force"));
		int durationDays = event.getOption("duration-days", OptionMapping::getAsInt);
		forceRepository.updateFreezeDuration(force.id(), durationDays);
		replyPrivate(event, durationDays == 0
				? "Unfroze **" + force.acronym() + "**."
				: "Froze **" + force.acronym() + "** for " + durationDays + " days.");
	}

	private void updateTerritory(SlashCommandInteractionEvent event, boolean add) throws DatabaseManagerException {
		requireStaff(event);
		Force force = requireForce(optionString(event, "force"));
		String territory = optionString(event, "territory");
		if (add) {
			forceRepository.addTerritory(force.id(), territory);
		} else {
			forceRepository.removeTerritory(force.id(), territory);
		}
		replyPrivate(event, (add ? "Added " : "Removed ") + "**" + territory + "** "
				+ (add ? "to " : "from ") + "**" + force.acronym() + "**.");
	}

	private void updateTag(SlashCommandInteractionEvent event, boolean add) throws DatabaseManagerException {
		Force force = resolveForce(event, optionalString(event, "force"));
		String tag = optionString(event, "tag");
		if (add) {
			forceRepository.addTag(force.id(), tag);
		} else {
			forceRepository.removeTag(force.id(), tag);
		}
		replyPrivate(event, (add ? "Added " : "Removed ") + "tag **" + tag + "** "
				+ (add ? "to " : "from ") + "**" + force.acronym() + "**.");
	}

	private Force resolveForce(SlashCommandInteractionEvent event, String requestedAcronym)
			throws DatabaseManagerException {
		return resolveForce(event, requestedAcronym, false, false);
	}

	private Force resolveForce(SlashCommandInteractionEvent event, String requestedAcronym,
			boolean cabinetOrDeveloperOnly,
			boolean allowDelegate)
			throws DatabaseManagerException {
		boolean mayManageAnyForce = cabinetOrDeveloperOnly
				? hasRole(event.getMember(), CABINET_ROLE) || hasRole(event.getMember(), DEVELOPER_ROLE)
				: isStaff(event);
		if (requestedAcronym != null) {
			Force force = requireForce(requestedAcronym);
			if (!mayManageAnyForce && !isForceMember(event, force, allowDelegate)) {
				throw new DatabaseManagerException("You are not authorized to update that force.");
			}
			return force;
		}
		if (mayManageAnyForce) {
			throw new DatabaseManagerException(
					"Choose a force when using this command as staff.");
		}
		Optional<Force> ownForce = forceRepository.getAllForces().stream()
				.filter(force -> isForceMember(event, force, allowDelegate)).findFirst();
		return ownForce.orElseThrow(() -> new DatabaseManagerException("You are not recorded as a force leader."));
	}

	private Force requireForce(String acronym) throws DatabaseManagerException {
		return forceRepository.getForceByAcronym(acronym)
				.orElseThrow(() -> new DatabaseManagerException("No recognized force has that acronym."));
	}

	private void requireStaff(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		if (!isStaff(event)) {
			throw new DatabaseManagerException("This command is limited to Cabinet, Cartography, and Developer staff.");
		}
	}

	private boolean isStaff(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		return hasRole(event.getMember(), CABINET_ROLE) || hasRole(event.getMember(), CARTOGRAPHER_ROLE)
				|| hasRole(event.getMember(), DEVELOPER_ROLE);
	}

	private boolean hasRole(Member member, String configKey) throws DatabaseManagerException {
		String roleId = databaseManager.getConfigKey(configKey);
		return member != null && member.getRoles().stream().map(Role::getId).anyMatch(roleId::equals);
	}

	private boolean isForceMember(SlashCommandInteractionEvent event, Force force, boolean allowDelegate) {
		return force.delegates().stream().anyMatch(delegate -> delegate.discordId().equals(event.getUser().getId())
				&& (allowDelegate || delegate.leader()));
	}

	private boolean isConfiguredGuild(SlashCommandInteractionEvent event) throws DatabaseManagerException {
		return event.getGuild() != null && event.getGuild().getId().equals(databaseManager.getConfigKey("SERVER"));
	}

	private static SubcommandData createSetup() {
		return new SubcommandData("create", "Recognize a new force")
				.addOption(OptionType.STRING, "force-acronym", "Unique force acronym", true)
				.addOption(OptionType.STRING, "force-name", "Unique force name", true)
				.addOption(OptionType.STRING, "map-color", "Unique map color in #RRGGBB format", true)
				.addOption(OptionType.STRING, "invite-info", "Information on how to join the force", true)
				.addOption(OptionType.INTEGER, "members", "Current enlisted member count", true)
				.addOption(OptionType.USER, "force-leader", "The force's initial leader", true);
	}

	private static SubcommandData deleteSetup() {
		return new SubcommandData("delete", "Derecognize and delete a force")
				.addOption(OptionType.STRING, "force", "Force acronym", true);
	}

	private static SubcommandData viewSetup() {
		return new SubcommandData("view", "View recognized forces and their details")
				.addOption(OptionType.STRING, "force-acronym", "A force acronym; omit to list all forces", false);
	}

	private static SubcommandData updateInfoSetup() {
		return new SubcommandData("info", "Update a force acronym or name")
				.addOption(OptionType.STRING, "new-acronym", "New unique force acronym", false)
				.addOption(OptionType.STRING, "new-name", "New unique force name", false)
				.addOption(OptionType.STRING, "force", "Force acronym (staff, or your own force as its leader)", false);
	}

	private static SubcommandData updateColorSetup() {
		return new SubcommandData("color", "Update a force map color")
				.addOption(OptionType.STRING, "map-color", "New unique #RRGGBB map color", true)
				.addOption(OptionType.STRING, "force", "Force acronym (staff, or your own force as its delegate)",
						false);
	}

	private static SubcommandData updateLeaderSetup() {
		return new SubcommandData("leader", "Transfer leadership to one of the force's delegates")
				.addOption(OptionType.USER, "new-leader", "Existing delegate to promote", true)
				.addOption(OptionType.BOOLEAN, "remove-previous-leader", "Remove the previous leader from the force",
						false)
				.addOption(OptionType.STRING, "force", "Force acronym (staff, or your own force as its leader)",
						false);
	}

	private static SubcommandData updateDelegateSetup() {
		return new SubcommandData("delegate", "Add, remove, or exchange force delegates")
				.addOption(OptionType.USER, "old-delegate", "Delegate to remove (optional when adding)", false)
				.addOption(OptionType.USER, "new-delegate", "Member to add (optional when removing)", false)
				.addOption(OptionType.STRING, "force", "Force acronym (staff, or your own force as its leader)", false);
	}

	private static SubcommandData updateMembersSetup() {
		return new SubcommandData("members", "Update a force's enlisted member count")
				.addOption(OptionType.INTEGER, "member-count", "Current enlisted member count", true)
				.addOption(OptionType.STRING, "force", "Force acronym (staff, or your force as a delegate)", false);
	}

	private static SubcommandData updateInviteSetup() {
		return new SubcommandData("invite", "Update information on how to join a force")
				.addOption(OptionType.STRING, "invite-info", "Joining information or invitation link", true)
				.addOption(OptionType.STRING, "force", "Force acronym (staff, or your force as a delegate)", false);
	}

	private static SubcommandData updateFreezeSetup() {
		return new SubcommandData("freeze", "Freeze or unfreeze a force")
				.addOption(OptionType.STRING, "force", "Force acronym", true)
				.addOption(OptionType.INTEGER, "duration-days", "Freeze duration in days; use 0 to unfreeze", true);
	}

	private static SubcommandData updateTerritorySetup(String name, String description) {
		return new SubcommandData(name, description)
				.addOption(OptionType.STRING, "force", "Force acronym", true)
				.addOption(OptionType.STRING, "territory", "Unique territory name", true);
	}

	private static SubcommandData updateTagSetup(String name, String description) {
		return new SubcommandData(name, description)
				.addOption(OptionType.STRING, "tag", "Unique force tag", true)
				.addOption(OptionType.STRING, "force", "Force acronym (staff, or your own force as its leader)", false);
	}

	private static String optionString(SlashCommandInteractionEvent event, String name) {
		return event.getOption(name, OptionMapping::getAsString);
	}

	private static String optionalString(SlashCommandInteractionEvent event, String name) {
		OptionMapping option = event.getOption(name);
		return option == null ? null : option.getAsString();
	}

	private static void replyPrivate(SlashCommandInteractionEvent event, String message) {
		if (event.isAcknowledged()) {
			event.getHook().sendMessage(message).setEphemeral(true).queue();
		} else {
			event.reply(message).setEphemeral(true).queue();
		}
	}
}
