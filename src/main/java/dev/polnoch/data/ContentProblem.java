package dev.polnoch.data;

import net.minecraft.resources.Identifier;

/**
 * A content file that could not be loaded.
 *
 * @param type    content type name, e.g. "balance"
 * @param id      entry id the file would have produced
 * @param file    resource location of the file
 * @param message what is wrong, naming the field
 */
public record ContentProblem(String type, Identifier id, Identifier file, String message) {
	/** Path of the file as it appears inside a mod jar or data pack. */
	public String filePath() {
		return "data/" + this.file.getNamespace() + "/" + this.file.getPath();
	}

	public String describe() {
		return "[" + this.type + "] " + this.id + " (" + this.filePath() + "): " + this.message;
	}
}
