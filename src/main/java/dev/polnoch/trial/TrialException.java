package dev.polnoch.trial;

import net.minecraft.network.chat.Component;

/** A round could not be started or changed; the message is for the player who asked. */
public final class TrialException extends Exception {
	private final transient Component component;

	public TrialException(Component component) {
		super(component.getString());
		this.component = component;
	}

	public Component component() {
		return this.component;
	}
}
