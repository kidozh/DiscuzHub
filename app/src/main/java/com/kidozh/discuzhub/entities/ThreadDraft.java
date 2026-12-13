package com.kidozh.discuzhub.entities;

import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.PrimaryKey;
import androidx.room.TypeConverters;

import com.kidozh.discuzhub.utilities.DateConverter;

import java.io.Serializable;
import java.util.Date;

@Entity
@TypeConverters(DateConverter.class)
public class ThreadDraft implements Serializable {
    @PrimaryKey(autoGenerate = true)
    private volatile int id;

    public String subject,content;
    // NULL identifies pre-account drafts. New guest drafts use uid 0.
    public Integer ownerUid, replyTid;
    public String editorData;
    public byte[] voiceClip;

    public Date lastUpdateAt;
    public int belongBBSId;
    public String fid,forumName,typeid,typeName,apiString;
    public String password = "", freeMessage="";

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    @Ignore
    public ThreadDraft(String subject, String content, Date lastUpdateAt, int belongBBSId, String fid, String forumName, String typeid, String typeName, String apiString) {
        this.subject = subject;
        this.content = content;
        this.lastUpdateAt = lastUpdateAt;
        this.belongBBSId = belongBBSId;
        this.fid = fid;
        this.forumName = forumName;
        this.typeid = typeid;
        this.typeName = typeName;
        this.apiString = apiString;
    }

    public ThreadDraft(int id, String subject, String content, Date lastUpdateAt, int belongBBSId, String fid, String forumName, String typeid, String typeName, String apiString, String password, String freeMessage) {
        this.id = id;
        this.subject = subject;
        this.content = content;
        this.lastUpdateAt = lastUpdateAt;
        this.belongBBSId = belongBBSId;
        this.fid = fid;
        this.forumName = forumName;
        this.typeid = typeid;
        this.typeName = typeName;
        this.apiString = apiString;
        this.password = password;
        this.freeMessage = freeMessage;
    }
}
