package org.rostyslav.forewa.focus_session;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import org.rostyslav.forewa.common.error.BadRequest;

/** Tracks field presence so omitted values differ from explicit nulls. */
public class FocusSessionModify {
    private Integer confirmedSeconds;
    private String note;
    private String correctionNote;
    private boolean confirmedSecondsProvided;
    private boolean noteProvided;
    private boolean correctionNoteProvided;

    public void setConfirmedSeconds(Integer confirmedSeconds) {
        this.confirmedSecondsProvided = true;
        this.confirmedSeconds = confirmedSeconds;
    }

    public void setNote(String note) {
        this.noteProvided = true;
        this.note = note;
    }

    public void setCorrectionNote(String correctionNote) {
        this.correctionNoteProvided = true;
        this.correctionNote = correctionNote;
    }

    @JsonAnySetter
    public void rejectUnknownField(String name, Object value) {
        throw new BadRequest("Unsupported focus session field");
    }

    public Integer confirmedSeconds() { return confirmedSeconds; }
    public String note() { return note; }
    public String correctionNote() { return correctionNote; }
    public boolean confirmedSecondsProvided() { return confirmedSecondsProvided; }
    public boolean noteProvided() { return noteProvided; }
    public boolean correctionNoteProvided() { return correctionNoteProvided; }
}
