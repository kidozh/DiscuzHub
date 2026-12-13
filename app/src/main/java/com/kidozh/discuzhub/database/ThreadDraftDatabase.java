package com.kidozh.discuzhub.database;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

import com.kidozh.discuzhub.daos.ThreadDraftDao;
import com.kidozh.discuzhub.entities.ThreadDraft;
import com.kidozh.discuzhub.utilities.DateConverter;


@Database(entities = {ThreadDraft.class},version = 5, exportSchema = true)
@TypeConverters(DateConverter.class)
public abstract class ThreadDraftDatabase extends RoomDatabase {
    private static final String DB_NAME = "bbsThreadDraftDatabase.db";
    private static volatile ThreadDraftDatabase instance;



    public static synchronized ThreadDraftDatabase getInstance(Context context){
        if(instance == null){
            instance = getDatabase(context);
        }
        return instance;
    }

    private static ThreadDraftDatabase getDatabase(final Context context){
        return Room.databaseBuilder(context, ThreadDraftDatabase.class,DB_NAME)
                .addMigrations(LegacyTables.ThreadDraft.migrations())
                .build();
    }

    public abstract ThreadDraftDao getbbsThreadDraftDao();


}
