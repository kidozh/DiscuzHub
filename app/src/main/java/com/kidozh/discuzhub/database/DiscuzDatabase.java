package com.kidozh.discuzhub.database;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

import com.kidozh.discuzhub.daos.DiscuzDao;
import com.kidozh.discuzhub.entities.Discuz;
import com.kidozh.discuzhub.utilities.DateConverter;


@Database(entities = {Discuz.class},version = 5, exportSchema = true)
@TypeConverters(DateConverter.class)
public abstract class DiscuzDatabase extends RoomDatabase {
    private static final String DB_NAME = "bbsInformation.db";
    private static volatile DiscuzDatabase instance;

    public static synchronized DiscuzDatabase getInstance(Context context){
        if(instance == null){
            instance = getDatabase(context);
        }
        return instance;
    }

    private static DiscuzDatabase getDatabase(final Context context){
        return Room.databaseBuilder(context, DiscuzDatabase.class,DB_NAME)
                .addMigrations(LegacyTables.Discuz.migrations())
                .build();
    }

    public static DiscuzDatabase getMainUIDatabase(final Context context){
        return Room.databaseBuilder(context, DiscuzDatabase.class,DB_NAME)
                .addMigrations(LegacyTables.Discuz.migrations())
                .allowMainThreadQueries()
                .build();
    }



    public abstract DiscuzDao getForumInformationDao();


}
