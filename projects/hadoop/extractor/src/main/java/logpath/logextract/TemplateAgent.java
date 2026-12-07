/*
 * LogPath test-log extractor for Apache Hadoop (HDFS).
 */
package logpath.logextract;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Java agent (-javaagent:logextract.jar) that adds one static call before each return of
 * {@code org.slf4j.helpers.MessageFormatter.arrayFormat(String, Object[], Throwable)}:
 * {@code TemplateCapture.formatted(result, messagePattern, argArray)}. Nothing else is changed: the method's result
 * and behaviour stay the same. See {@link TemplateCapture}.
 */
public final class TemplateAgent {

   private static final String TARGET = "org/slf4j/helpers/MessageFormatter";
   private static final String METHOD = "arrayFormat";
   private static final String DESC =
         "(Ljava/lang/String;[Ljava/lang/Object;Ljava/lang/Throwable;)Lorg/slf4j/helpers/FormattingTuple;";

   private TemplateAgent() {
   }

   public static void premain(String args, Instrumentation inst) {
      inst.addTransformer(new ClassFileTransformer() {
         @Override
         public byte[] transform(ClassLoader loader, String className, Class<?> redefined, ProtectionDomain pd,
               byte[] bytes) {
            if (!TARGET.equals(className)) {
               return null;
            }
            try {
               return instrument(bytes);
            } catch (Throwable t) {
               System.err.println("[logextract] MessageFormatter not instrumented, no message templates: " + t);
               return null;
            }
         }
      });
   }

   static byte[] instrument(byte[] bytes) {
      ClassReader reader = new ClassReader(bytes);
      ClassWriter writer = new ClassWriter(reader, 0);
      boolean[] found = { false };
      reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
         @Override
         public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] exc) {
            MethodVisitor mv = super.visitMethod(access, name, desc, sig, exc);
            if (!METHOD.equals(name) || !DESC.equals(desc) || (access & Opcodes.ACC_STATIC) == 0) {
               return mv;
            }
            found[0] = true;
            return new MethodVisitor(Opcodes.ASM9, mv) {
               @Override
               public void visitInsn(int opcode) {
                  if (opcode == Opcodes.ARETURN) {
                     // stack: tuple -> tuple, tuple, pattern, args
                     super.visitInsn(Opcodes.DUP);
                     super.visitVarInsn(Opcodes.ALOAD, 0);
                     super.visitVarInsn(Opcodes.ALOAD, 1);
                     super.visitMethodInsn(Opcodes.INVOKESTATIC, "logpath/logextract/TemplateCapture", "formatted",
                           "(Ljava/lang/Object;Ljava/lang/String;[Ljava/lang/Object;)V", false);
                  }
                  super.visitInsn(opcode);
               }

               @Override
               public void visitMaxs(int maxStack, int maxLocals) {
                  super.visitMaxs(maxStack + 3, maxLocals);
               }
            };
         }
      }, 0);
      if (!found[0]) {
         throw new IllegalStateException("arrayFormat" + DESC + " not found");
      }
      TemplateCapture.agentActive = true;
      return writer.toByteArray();
   }
}
