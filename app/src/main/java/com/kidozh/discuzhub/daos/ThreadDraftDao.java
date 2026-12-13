package com.kidozh.discuzhub.daos;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import com.kidozh.discuzhub.entities.ThreadDraft;

import java.util.List;

@Dao
public interface ThreadDraftDao {

    // Keep audio out of the observable list. Read it only when opening or undoing a deletion.
    @Query("SELECT id, subject, content, lastUpdateAt, belongBBSId, fid, forumName, typeid, typeName, " +
           "apiString, password, freeMessage, ownerUid, replyTid, editorData, NULL AS voiceClip " +
           "FROM ThreadDraft WHERE belongBBSId=:site AND (ownerUid=:uid OR ownerUid IS NULL) ORDER BY lastUpdateAt DESC")
    LiveData<List<ThreadDraft>> forAccount(int site, int uid);

    @Query("SELECT * FROM ThreadDraft WHERE id=:id AND belongBBSId=:site AND (ownerUid=:uid OR ownerUid IS NULL)")
    ThreadDraft find(int site, int uid, int id);

    @Query("DELETE FROM ThreadDraft WHERE belongBBSId=:site AND ownerUid=:uid")
    void clearAccount(int site, int uid);

    @Query("SELECT COUNT(id) FROM ThreadDraft")
    LiveData<Integer> getDraftNumber();

    @Insert
    void insert(ThreadDraft... ThreadDrafts);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(ThreadDraft ThreadDraft);

    @Update
    void update(ThreadDraft... ThreadDrafts);

    @Update
    void update(ThreadDraft ThreadDraft);

    @Delete
    void delete(ThreadDraft ThreadDraft);

    @Query("DELETE FROM ThreadDraft WHERE belongBBSId=:bbsid")
    void deleteAllForumInformation(int bbsid);

    @Query("SELECT COUNT(id) FROM ThreadDraft WHERE belongBBSId =:bbsid")
    LiveData<Integer> getAllDraftsCount(int bbsid);
}
