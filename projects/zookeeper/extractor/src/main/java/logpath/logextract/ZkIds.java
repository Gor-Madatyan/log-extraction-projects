/*
 * LogPath test-log extractor for Apache ZooKeeper (zookeeper-server). The patterns come from the earlier ZooKeeper
 * log-capture prototype (dev/docker/zk-test, capture 1.1.0) of this research project.
 */
package logpath.logextract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ext.zk_ids: the ZooKeeper identifiers a record mentions, for grouping records of one client session, one
 * transaction or one quorum member across threads and test sessions (SCHEMA.md, "Extension fields").
 * <ul>
 * <li>session_ids: client session ids ({@code 0x<hex>} after the word session / sessionid / session id);</li>
 * <li>zxids: transaction ids (after zxid-words, in the few messages that name a zxid without the word, and in txn
 * log / snapshot file names {@code log.<hex>}, {@code snapshot.<hex>});</li>
 * <li>server_ids: quorum server ids (the MDC value {@code myid} of the logging thread when it is a number, ids in
 * the thread name such as {@code QuorumPeer[myid=1]} or {@code SendWorker:2}, then sid / myid / leader in the
 * text).</li>
 * </ul>
 * Session ids and zxids are normalised to {@code 0x} + lower-case hex without leading zeros (Long.toHexString), server
 * ids to their decimal digits. Each list keeps the order of first appearance without duplicates. The text searched is
 * the message, then the message of every throwable along the cause chain.
 */
final class ZkIds {

   // ZooKeeper prints session ids and zxids alike as 0x<hex> (Long.toHexString); only the words in front tell them
   // apart, so every pattern is anchored on its context words.
   private static final String HEX = "([0-9a-f]{1,16})(?![0-9a-z])";
   static final Pattern SESSION = Pattern.compile("(?i)(?:(?<![a-z0-9_])session(?:[ _]?id)?"
         + "|session closing|revalidating client)\\s*[:=]?\\s*0x" + HEX);
   // zxid words (zxid, pzxid, lastProcessedZxid, zxidToSend, "zxid of leader is"), messages that name a zxid without
   // the word, the three messages that print a zxid's hex without 0x, and txn log / snapshot file names.
   static final Pattern ZXID = Pattern.compile("(?i)(?:zxid[a-z]*[a-z ]{0,25}?|snapshotting:"
         + "|getting a (?:diff|snapshot) from (?:the )?leader"
         + "|truncating log to get in sync with the leader"
         + "|first proposal|committing|(?:min|max)committedlog)\\s*[:=]?\\s*0x" + HEX
         + "|(?:newleader proposal has zxid of|newleader ack to leader with zxid"
         + "|committing(?= [0-9a-f]+ without seeing txn))\\s+" + HEX
         + "|(?<![\\w.])(?:log|snapshot)\\." + HEX);
   // sid / myid / leader followed by a decimal id; not part of an IP address (127.0.0.1).
   static final Pattern SERVER = Pattern.compile("(?i)(?<![a-z0-9_])(?:n\\.)?"
         + "(?:sid|myid|my id|server ?id|leader)\\s*[:=]?\\s*(\\d{1,19})(?!\\w|\\.\\d)");
   // Thread names ZooKeeper builds from a server id. Own id: QuorumPeer[myid=1](...), WorkerSender/WorkerReceiver
   // [myid=1], QuorumConnectionThread-[myid=1]-0, ProcessThread(sid:1 cport:..), SyncThread:1, CommitProcessor:1,
   // *RequestProcessor:1, LearnerSender:1. Peer id: SendWorker:2, RecvWorker:2, QuorumConnectionReqThread-2. Worker
   // indexes (NIOWorkerThread-3) are not ids.
   static final Pattern THREAD_SERVER = Pattern.compile("\\[myid=(\\d{1,19})\\]"
         + "|\\(sid:(\\d{1,19})(?!\\d)"
         + "|^(?:SyncThread|CommitProcessor|FollowerRequestProcessor|ObserverRequestProcessor"
         + "|ReadOnlyRequestProcessor|LearnerSender|SendWorker|RecvWorker):(\\d{1,19})$"
         + "|^QuorumConnectionReqThread-(\\d{1,19})$");
   private static final Pattern DECIMAL = Pattern.compile("\\d{1,19}");

   private ZkIds() {
   }

   /** The value of ext.zk_ids for a record that mentions no identifier (lifecycle records). */
   static Map<String, Object> empty() {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("session_ids", Collections.emptyList());
      m.put("zxids", Collections.emptyList());
      m.put("server_ids", Collections.emptyList());
      return m;
   }

   /**
    * @param texts message first, then the messages of the throwable chain (null entries are skipped)
    * @param mdcMyid MDC value "myid" of the logging thread (a number on server threads, host:port on client threads)
    * @param thread name of the logging thread
    */
   static Map<String, Object> extract(List<String> texts, String mdcMyid, String thread) {
      Set<String> sessions = new LinkedHashSet<>();
      Set<String> zxids = new LinkedHashSet<>();
      Set<String> servers = new LinkedHashSet<>();
      if (mdcMyid != null && DECIMAL.matcher(mdcMyid).matches()) {
         servers.add(mdcMyid);
      }
      if (thread != null) {
         for (Matcher m = THREAD_SERVER.matcher(thread); m.find();) {
            for (int g = 1; g <= m.groupCount(); g++) {
               if (m.group(g) != null) {
                  servers.add(m.group(g));
               }
            }
         }
      }
      for (String s : texts) {
         if (s == null) {
            continue;
         }
         for (Matcher m = SESSION.matcher(s); m.find();) {
            String id = hex(m.group(1));
            if (!"0x0".equals(id)) { // 0x0 = no session yet
               sessions.add(id);
            }
         }
         for (Matcher m = ZXID.matcher(s); m.find();) {
            int g = m.group(1) != null ? 1 : m.group(2) != null ? 2 : 3;
            zxids.add(hex(m.group(g)));
         }
         for (Matcher m = SERVER.matcher(s); m.find();) {
            servers.add(m.group(1));
         }
      }
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("session_ids", new ArrayList<>(sessions));
      out.put("zxids", new ArrayList<>(zxids));
      out.put("server_ids", new ArrayList<>(servers));
      return out;
   }

   /** Message texts of a record: the message, then each throwable message along the cause chain. */
   static List<String> texts(String message, StackTraces.View throwable) {
      List<String> texts = new ArrayList<>();
      texts.add(message);
      Set<Object> seen = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
      for (StackTraces.View v = throwable; v != null && seen.add(v.identity()); v = v.cause()) {
         texts.add(v.message());
      }
      return texts;
   }

   /** 0x + lower-case hex without leading zeros, as Long.toHexString prints it. */
   private static String hex(String digits) {
      return "0x" + Long.toHexString(Long.parseUnsignedLong(digits, 16));
   }
}
