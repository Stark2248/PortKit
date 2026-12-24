import java.io.*;
import java.util.Optional;

class DropTest {
    static void check(String answers,Boolean expected) throws IOException {
        var result=PortKit.confirmDrop(new BufferedReader(new StringReader(answers)),"15438");
        if(!result.equals(Optional.ofNullable(expected))) throw new AssertionError(answers);
    }
    public static void main(String[] args) throws IOException {
        check("",null);
        check("\n\n",null);
        check("n\ny\n",false);
        check("\nyes\n",false);
        check("maybe\ny\n",null);
        check("y\n15439\ny\n",null);
        check("yes\n15438\n",null);
        check("y\n15438\nno\n",null);
        check("Y\n15438\nYES\n",true);
        for(String answer:new String[]{"","\n","y\n","15439\n"})
            if(PortKit.confirmReplace(new BufferedReader(new StringReader(answer)),"Reset?","15438")) throw new AssertionError(answer);
        if(!PortKit.confirmReplace(new BufferedReader(new StringReader("15438\n")),"Reset?","15438")) throw new AssertionError("port");
        if(!PortKit.message("{\"error\":\"Type \\\"a\\\".\\nRetry\"}").equals("Type \"a\".\nRetry")) throw new AssertionError("message");
        if(!PortKit.quote("a\"\\\n").equals("\"a\\\"\\\\\\u000a\"")) throw new AssertionError("quote");
        String reply="{\"token\":\"0af\",\"file\":\"postgres-17-1.portkit.tar.gz\",\"size\":123}";
        if(!PortKit.field(reply,"token").equals("0af") || !PortKit.field(reply,"file").equals("postgres-17-1.portkit.tar.gz")
            || !PortKit.field(reply,"size").equals("123")) throw new AssertionError("field");
        var env=PortKit.environment("# postgres\nDATABASE_URL=postgresql://a:b@h/x?y=z\n\nnot a setting\nEMPTY=\n");
        if(!env.equals(java.util.Map.of("DATABASE_URL","postgresql://a:b@h/x?y=z","EMPTY",""))) throw new AssertionError(env);
        var folder=java.nio.file.Files.createTempDirectory("portkit");
        var npm=java.nio.file.Files.createFile(folder.resolve("npm.cmd"));
        try {
            if(!PortKit.resolve("npm","missing;"+folder,".EXE;.CMD").equals(npm.toString())) throw new AssertionError("npm.cmd");
            if(!PortKit.resolve("other",folder.toString(),".EXE;.CMD").equals("other")) throw new AssertionError("other");
            if(!PortKit.resolve("./npm",folder.toString(),".CMD").equals("./npm")) throw new AssertionError("relative");
        } finally {
            java.nio.file.Files.delete(npm);
            java.nio.file.Files.delete(folder);
        }
        System.out.println("Drop confirmation checks passed.");
    }
}
