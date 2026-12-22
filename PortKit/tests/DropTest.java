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
        System.out.println("Drop confirmation checks passed.");
    }
}
