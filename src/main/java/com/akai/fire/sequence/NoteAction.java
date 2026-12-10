package com.akai.fire.sequence;

import java.util.List;

public class NoteAction {
	public enum Type {
		CLEAR, COPY_PAD;
	}

	private final int destPadIndex;
	private final int srcPadIndex;
	private final Type type;
	private final List<NoteSnapshot> copyNotes;

	NoteAction(final int srcPadIndex, final int destPadIndex, final Type type) {
		this(srcPadIndex, destPadIndex, type, null);
	}

	NoteAction(final int srcPadIndex, final int destPadIndex, final Type type, final List<NoteSnapshot> copyNotes) {
		this.destPadIndex = destPadIndex;
		this.srcPadIndex = srcPadIndex;
		this.type = type;
		this.copyNotes = copyNotes == null ? List.of() : List.copyOf(copyNotes);
	}

	public Type getType() {
		return type;
	}

	public int getSrcPadIndex() {
		return srcPadIndex;
	}

	public int getDestPadIndex() {
		return destPadIndex;
	}

	public List<NoteSnapshot> getCopyNotes() {
		return copyNotes;
	}

}
