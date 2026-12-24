package local.portkit.service;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/**
 * Checks an exported data file without unpacking it. The file may come from someone else, so every entry has to
 * stay inside the data folder, and a damaged download has to fail before a server is touched.
 */
final class DataArchive {
    static final String META="portkit-export.json";
    record Info(JsonNode meta,long bytes) {}
    private static final int BLOCK=512;

    private DataArchive() {}

    static Info inspect(Path file,ObjectMapper json) {
        try(var input=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file),65536),65536))) {
            return read(input,json);
        } catch(IOException e) {
            throw new IllegalArgumentException("This is not a complete PortKit data file. Nothing was changed.",e);
        }
    }

    private static Info read(DataInputStream input,ObjectMapper json) throws IOException {
        byte[] header=new byte[BLOCK];
        JsonNode meta=null;
        String longName=null,longLink=null;
        boolean root=false;
        long bytes=0;
        var links=new HashSet<String>();
        while(true) {
            input.readFully(header);
            if(blank(header)) break;
            checksum(header);
            long size=number(header,124,12);
            char type=header[156]==0?'0':(char)header[156];
            if(type=='L' || type=='K') {
                if(size>65536) throw invalid();
                String text=text(content(input,size),0,(int)size);
                if(type=='L') longName=text; else longLink=text;
                continue;
            }
            String name=longName!=null?longName:name(header),link=longLink!=null?longLink:text(header,157,100);
            longName=longLink=null;
            if(meta==null) {
                if(!name.equals(META) || type!='0' || size>4096) throw invalid();
                meta=json.readTree(content(input,size));
                if(meta==null || meta.path("format").asInt()!=1) throw new IllegalArgumentException("This data file needs a newer PortKit version. Nothing was changed.");
                continue;
            }
            // Regular files, hard links, symbolic links and folders. Devices and pipes have no place in database data.
            if("0125".indexOf(type)<0 || type!='0' && size!=0) throw invalid();
            if(name.endsWith("/")) name=name.substring(0,name.length()-1);
            inside(name,links);
            if(name.equals("data")) {
                if(type!='5') throw invalid();
                root=true;
            }
            if(type=='1') inside(link,links);
            if(type=='2') links.add(name);
            bytes=Math.addExact(bytes,Math.addExact(size,4096));
            input.skipNBytes(padded(size));
        }
        // Reading to the end also verifies the gzip checksum.
        input.transferTo(OutputStream.nullOutputStream());
        if(!root) throw invalid();
        return new Info(meta,bytes);
    }

    // No entry may leave the data folder, directly or through a link that was unpacked before it.
    private static void inside(String name,Set<String> links) {
        String path="";
        for(String part:name.split("/",-1)) {
            if(part.isEmpty() || part.equals(".") || part.equals("..") || part.indexOf('\0')>=0) throw invalid();
            path=path.isEmpty()?part:path+"/"+part;
            if(links.contains(path)) throw invalid();
        }
        if(!name.equals("data") && !name.startsWith("data/")) throw invalid();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("This is not a valid PortKit data file. Nothing was changed.");
    }

    private static byte[] content(DataInputStream input,long size) throws IOException {
        byte[] data=input.readNBytes((int)size);
        if(data.length!=size) throw new EOFException();
        input.skipNBytes(padded(size)-size);
        return data;
    }

    private static long padded(long size) { return Math.addExact(size,(BLOCK-size%BLOCK)%BLOCK); }

    private static boolean blank(byte[] header) {
        for(byte b:header) if(b!=0) return false;
        return true;
    }

    private static void checksum(byte[] header) {
        long sum=0;
        for(int i=0;i<BLOCK;i++) sum+=i>=148 && i<156?' ':header[i]&0xff;
        if(sum!=number(header,148,8)) throw invalid();
    }

    private static String name(byte[] header) {
        String name=text(header,0,100);
        // GNU archives use this area for other fields. Only POSIX headers store a prefix here.
        String prefix=header[262]==0?text(header,345,155):"";
        return prefix.isEmpty()?name:prefix+"/"+name;
    }

    private static String text(byte[] data,int start,int length) {
        int end=start;
        while(end<start+length && data[end]!=0) end++;
        return new String(data,start,end-start,StandardCharsets.UTF_8);
    }

    // Octal text, or binary for files above 8 GiB.
    private static long number(byte[] header,int start,int length) {
        long value=0;
        if((header[start]&0x80)!=0) {
            for(int i=start;i<start+length;i++) {
                if(value>>>55!=0) throw invalid();
                value=value<<8|(i==start?header[i]&0x7f:header[i]&0xff);
            }
            return value;
        }
        String digits=text(header,start,length).strip();
        if(!digits.matches("[0-7]{0,12}")) throw invalid();
        return digits.isEmpty()?0:Long.parseLong(digits,8);
    }
}
