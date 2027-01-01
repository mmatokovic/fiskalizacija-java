import com.sun.source.tree.ClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;

import javax.lang.model.element.Modifier;
import javax.tools.ToolProvider;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

class CheckRecordLayout {
    public static void main(String[] args) throws Exception {
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var files = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            var task = (JavacTask) compiler.getTask(null, files, null, List.of("-proc:none"), null,
                    files.getJavaFileObjectsFromStrings(List.of(args)));
            var positions = Trees.instance(task).getSourcePositions();
            var violations = new ArrayList<String>();
            for (var unit : task.parse()) {
                var source = unit.getSourceFile().getCharContent(true);
                new TreeScanner<Void, Void>() {
                    @Override
                    public Void visitClass(ClassTree node, Void unused) {
                        if (node.getKind() == Tree.Kind.RECORD) {
                            for (var member : node.getMembers()) {
                                // Records cannot declare additional instance fields.
                                if (member instanceof VariableTree field
                                        && !field.getModifiers().getFlags().contains(Modifier.STATIC)) {
                                    long start = positions.getStartPosition(unit, field);
                                    long line = unit.getLineMap().getLineNumber(start);
                                    long lineStart = unit.getLineMap().getStartPosition(line);
                                    if (!source.subSequence((int) lineStart, (int) start).toString().isBlank()) {
                                        violations.add("%s:%d: record component %s must start on its own line".formatted(
                                                unit.getSourceFile().getName(), line, field.getName()));
                                    }
                                }
                            }
                        }
                        return super.visitClass(node, unused);
                    }
                }.scan(unit, null);
            }
            if (!violations.isEmpty()) {
                violations.forEach(System.err::println);
                System.exit(1);
            }
        }
    }
}
