package de.philipp.amplerlocal;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class ArchiveBackup {
    private ArchiveBackup() {}

    static void export(Context context, OutputStream target) throws IOException {
        context.deleteDatabase("fahrtenbuch.db-wal");
        context.deleteDatabase("fahrtenbuch.db-shm");
        File db=context.getDatabasePath("fahrtenbuch.db");
        try (ZipOutputStream zip=new ZipOutputStream(target)) {
            if(db.exists()) addFile(zip,"database/fahrtenbuch.db",db);
            File prefs=new File(context.getApplicationInfo().dataDir,"shared_prefs");
            if(prefs.isDirectory()) {
                File[] files=prefs.listFiles();
                if(files!=null) for(File file:files) if(file.isFile() && file.getName().endsWith(".xml"))
                    addFile(zip,"preferences/"+file.getName(),file);
            }
        }
    }

    private static void addFile(ZipOutputStream zip,String name,File file) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        try(InputStream in=new FileInputStream(file)) {
            byte[] buffer=new byte[8192]; int count;
            while((count=in.read(buffer))>=0) zip.write(buffer,0,count);
        }
        zip.closeEntry();
    }

    static void restore(Context context, InputStream source) throws IOException {
        File dataDir=new File(context.getApplicationInfo().dataDir);
        try(ZipInputStream zip=new ZipInputStream(source)) {
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null) {
                String name=entry.getName();
                if(name.startsWith("database/fahrtenbuch.db")) {
                    context.deleteDatabase("fahrtenbuch.db");
                    copy(zip,context.getDatabasePath("fahrtenbuch.db"));
                } else if(name.startsWith("preferences/")) {
                    String file=name.substring("preferences/".length());
                    if(file.isEmpty() || file.contains("/") || file.contains("..")) continue;
                    File prefs=new File(dataDir,"shared_prefs");
                    if(!prefs.isDirectory() && !prefs.mkdirs()) throw new IOException("Shared preferences konnte nicht erstellt werden");
                    copy(zip,new File(prefs,file));
                }
                zip.closeEntry();
            }
        }
    }

    private static void copy(InputStream in,File target) throws IOException {
        File parent=target.getParentFile();
        if(parent!=null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Zielverzeichnis konnte nicht erstellt werden");
        try(OutputStream out=new FileOutputStream(target)) {
            byte[] buffer=new byte[8192]; int count;
            while((count=in.read(buffer))>=0) out.write(buffer,0,count);
        }
    }
}
