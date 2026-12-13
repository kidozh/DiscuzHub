package com.kidozh.discuzhub.entities;

public class UploadAttachment {
    public final int aid;
    public final String fileName, description;

    public UploadAttachment(int aid, String fileName) {
        this.aid = aid;
        this.fileName = fileName;
        this.description = fileName;
    }
    public UploadAttachment(int aid, String fileName, String description) {
        this.aid = aid;
        this.fileName = fileName;
        this.description = description;
    }
}
