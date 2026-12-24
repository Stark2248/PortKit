package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import static org.junit.jupiter.api.Assertions.*;

class DataArchiveTest {
    static final String META="{\"format\":1,\"service\":\"postgres\",\"image\":\"postgres:16-alpine\",\"arch\":\"arm64\"}";
    @TempDir Path root;

    record Entry(String name,char type,String content,String link) {
        static Entry file(String name,String content) { return new Entry(name,'0',content,""); }
        static Entry folder(String name) { return new Entry(name,'5',"",""); }
    }

    static byte[] tar(List<Entry> entries) throws IOException {
        var out=new ByteArrayOutputStream();
        for(var entry:entries) {
            byte[] content=entry.content.getBytes(StandardCharsets.UTF_8),header=new byte[512];
            put(header,0,entry.name);
            put(header,100,entry.type=='5'?"0000755":"0000644");
            put(header,108,"0000000"); put(header,116,"0000000");
            put(header,124,String.format("%011o",content.length)); put(header,136,"00000000000");
            header[156]=(byte)entry.type;
            put(header,157,entry.link);
            put(header,257,"ustar  ");
            Arrays.fill(header,148,156,(byte)' ');
            int sum=0;
            for(byte b:header) sum+=b&0xff;
            put(header,148,String.format("%06o\0 ",sum));
            out.write(header);
            out.write(content);
            out.write(new byte[(512-content.length%512)%512]);
        }
        out.write(new byte[1024]);
        return out.toByteArray();
    }
    private static void put(byte[] header,int at,String text) {
        byte[] data=text.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(data,0,header,at,data.length);
    }
    static Path write(Path file,Entry... entries) throws IOException {
        try(var gzip=new GZIPOutputStream(Files.newOutputStream(file))) { gzip.write(tar(List.of(entries))); }
        return file;
    }
    private DataArchive.Info inspect(Entry... entries) throws IOException {
        return DataArchive.inspect(write(root.resolve("a.tar.gz"),entries),new ObjectMapper());
    }
    private static final Entry HEAD=Entry.file(DataArchive.META,META),DATA=Entry.folder("data/");

    @Test void readsMetadataAndSize() throws Exception {
        String deep="data/"+"d".repeat(150);
        var info=inspect(HEAD,DATA,Entry.file("data/PG_VERSION","16"),new Entry("data/mysql.sock",'2',"","/var/run/mysqld.sock"),
            new Entry("././@LongLink",'L',deep+"\0",""),Entry.file(deep.substring(0,99),"x".repeat(1000)));
        assertEquals("postgres",info.meta().path("service").asText());
        assertEquals(4*4096+2+1000,info.bytes());
    }

    @Test void refusesEntriesOutsideTheDataFolder() throws Exception {
        for(String name:List.of("/etc/passwd","../x","data/../../x","data//x","other/x","data/./x","database/x"))
            assertThrows(IllegalArgumentException.class,()->inspect(HEAD,DATA,Entry.file(name,"x")),name);
        var link=new Entry("data/link",'2',"","/");
        assertThrows(IllegalArgumentException.class,()->inspect(HEAD,DATA,link,Entry.file("data/link/etc","x")));
        assertThrows(IllegalArgumentException.class,()->inspect(HEAD,DATA,link,Entry.file("data/link","x")));
        assertThrows(IllegalArgumentException.class,()->inspect(HEAD,DATA,new Entry("data/hard",'1',"","/etc/passwd")));
        for(char type:new char[]{'3','4','6','x','g'})
            assertThrows(IllegalArgumentException.class,()->inspect(HEAD,DATA,new Entry("data/dev",type,"","")),""+type);
        assertThrows(IllegalArgumentException.class,()->inspect(HEAD,DATA,new Entry("././@LongLink",'L',"data/../../x\0",""),Entry.file("data/ok","x")));
        assertThrows(IllegalArgumentException.class,()->inspect(HEAD,new Entry("data",'2',"","/")));
    }

    @Test void refusesOtherAndDamagedFiles() throws Exception {
        assertThrows(IllegalArgumentException.class,()->inspect(DATA,HEAD));
        assertThrows(IllegalArgumentException.class,()->inspect(HEAD));
        assertThrows(IllegalArgumentException.class,()->inspect(Entry.file(DataArchive.META,"{\"format\":2}"),DATA));
        assertThrows(IllegalArgumentException.class,()->inspect(Entry.file(DataArchive.META,"not json"),DATA));
        var json=new ObjectMapper();
        Path text=Files.writeString(root.resolve("text"),"select 1;");
        assertThrows(IllegalArgumentException.class,()->DataArchive.inspect(text,json));
        byte[] whole=Files.readAllBytes(write(root.resolve("ok"),HEAD,DATA,Entry.file("data/x","hello".repeat(500))));
        for(int length:new int[]{0,20,whole.length/2,whole.length-4}) {
            Path cut=Files.write(root.resolve("cut"),Arrays.copyOf(whole,length));
            assertThrows(IllegalArgumentException.class,()->DataArchive.inspect(cut,json),""+length);
        }
        whole[whole.length-6]^=1;
        Path flipped=Files.write(root.resolve("flipped"),whole);
        assertThrows(IllegalArgumentException.class,()->DataArchive.inspect(flipped,json));
    }

    @Test @DisabledOnOs(OS.WINDOWS) void scriptsMoveDataBetweenVolumesAndKeepItWhenUnpackingFails() throws Exception {
        Path source=Files.createDirectories(root.resolve("export/data/base")).getParent(),to=Files.createDirectories(root.resolve("to/old")).getParent();
        Files.writeString(source.resolve("base/1"),"rows");
        Files.writeString(source.resolve(".hidden"),"h");
        Files.writeString(to.resolve("old/data"),"old");
        Path file=root.resolve("out.tar.gz");
        assertEquals(0,run(SnapshotService.EXPORT.replace("/export",root.resolve("export").toString()),null,file));
        Path broken=Files.write(root.resolve("broken"),Arrays.copyOf(Files.readAllBytes(file),60));
        String load=SnapshotService.IMPORT.replace("/to",to.toString());
        assertNotEquals(0,run(load,broken,null));
        assertEquals("old",Files.readString(to.resolve("old/data")));
        assertEquals(0,run(load,file,null));
        try(var files=Files.list(to)) { assertEquals(Set.of("base",".hidden"),new HashSet<>(files.map(p->p.getFileName().toString()).toList())); }
        assertEquals("rows",Files.readString(to.resolve("base/1")));
    }
    private static int run(String script,Path in,Path out) throws Exception {
        var builder=new ProcessBuilder("sh","-c",script,"sh",META).redirectError(ProcessBuilder.Redirect.DISCARD)
            .redirectOutput(out==null?ProcessBuilder.Redirect.DISCARD:ProcessBuilder.Redirect.to(out.toFile()));
        if(in!=null) builder.redirectInput(in.toFile());
        return builder.start().waitFor();
    }
}
