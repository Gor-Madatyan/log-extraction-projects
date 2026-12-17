package logextract;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestPlan;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathRoots;
import static org.junit.platform.launcher.EngineFilter.includeEngines;

/** Lists Jupiter methods without executing tests, so a bad selection can fail before any Surefire fork. */
public final class SelectionCatalog {
   private SelectionCatalog() {
   }

   public static void main(String[] args) {
      LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
            .selectors(selectClasspathRoots(Set.of(Path.of(args[0]))))
            .filters(includeEngines("junit-jupiter"))
            .build();
      TestPlan plan = LauncherFactory.create().discover(request);
      Set<String> methods = new TreeSet<>();
      for (var root : plan.getRoots()) {
         for (var node : plan.getDescendants(root)) {
            if (node.getSource().orElse(null) instanceof MethodSource method) {
               String className = method.getClassName().split("\\$", 2)[0];
               methods.add(className + "#" + method.getMethodName());
            }
         }
      }
      methods.forEach(System.out::println);
   }
}
