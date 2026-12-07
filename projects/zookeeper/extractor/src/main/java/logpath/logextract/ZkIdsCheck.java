/*
 * LogPath test-log extractor for Apache ZooKeeper (zookeeper-server).
 */
package logpath.logextract;

import java.util.List;
import java.util.Map;

/**
 * Self-check of {@link ZkIds} against real ZooKeeper 3.9 log messages and thread names (from the earlier prototype's
 * ExtractorCheck). Not a ZooKeeper test: it exercises only the harness's own regular expressions. Run once by the
 * Dockerfile right after the extractor is packaged; a failure fails the image build.
 * {@code java -cp logextract.jar logpath.logextract.ZkIdsCheck}
 */
public final class ZkIdsCheck {

   private static int failures;
   private static int checks;

   private ZkIdsCheck() {
   }

   public static void main(String[] args) {
      String none = "[] [] []";
      check("Expiring session 0x1000a3f2c4b0000, timeout of 4000ms exceeded", null, null, null,
            "[0x1000a3f2c4b0000] [] []");
      check("Session establishment complete on server localhost/127.0.0.1:11222, session id ="
            + " 0x100000c2c4b0003, negotiated timeout = 30000", null, null, null, "[0x100000c2c4b0003] [] []");
      check("Closed socket connection for client /127.0.0.1:5000 which had sessionid 0x0000000000ABCdef", null, null,
            null, "[0xabcdef] [] []");
      // 0x0 = no session yet; "closeSession" is not the word "session"
      check("Session 0x0 for server null, Closing socket connection. closeSession(0x5)", null, null, null, none);
      check("sessionid:0x1 type:create cxid:0x2 zxid:0x100000003 txntype:1", null, null, null,
            "[0x1] [0x100000003] []");
      check("Snapshotting: 0x100000003 to /tmp/x/version-2/snapshot.100000003", null, null, null,
            "[] [0x100000003] []");
      check("Creating new log file: log.200000001", null, null, null, "[] [0x200000001] []");
      check("Getting a diff from the leader 0x300000000", null, null, null, "[] [0x300000000] []");
      check("Getting a snapshot from leader 0x300000002", null, null, null, "[] [0x300000002] []");
      check("Truncating log to get in sync with the leader 0x200000005", null, null, null, "[] [0x200000005] []");
      check("DIFF sync got first proposal 0x200000006", null, null, null, "[] [0x200000006] []");
      // hex printed without 0x
      check("Sent NEWLEADER ack to leader with zxid 100000000", null, null, null, "[] [0x100000000] []");
      check("NEWLEADER proposal has Zxid of 100000000", null, null, null, "[] [0x100000000] []");
      check("Committing 1f without seeing txn", null, null, null, "[] [0x1f] []");
      check("Sending DIFF zxid=0x5 for peer sid: 2, peerLastZxid=0x4", null, null, null, "[] [0x5, 0x4] [2]");
      check("Notification: my state:LOOKING; n.sid:1, n.state:LOOKING, n.leader:3, n.round:0x1,"
            + " n.peerEpoch:0x0, n.zxid:0x0, message format version:0x2, n.config version:0x0", null, "2", null,
            "[] [0x0] [2, 1, 3]");
      check("Have smaller server identifier, so dropping the connection: (myId:1 --> sid:2)", null, null, null,
            "[] [] [1, 2]");
      // IP addresses, log.dir, LEADER ELECTION TOOK are not ids; a host:port MDC myid is not a server id
      check("FOLLOWING - LEADER ELECTION TOOK - 52 MS; leader 127.0.0.1:2888; log.dir=/x", null, "127.0.0.1:2181",
            null, none);
      check("Unexpected exception", new java.io.IOException("Unable to read additional data from server sessionid 0x7f"),
            null, null, "[0x7f] [] []");
      // server ids from thread names: MDC first, then thread, then message
      check("x", null, "1", "QuorumPeer[myid=1](plain=127.0.0.1:11222)(secure=disabled)", "[] [] [1]");
      check("x", null, null, "WorkerReceiver[myid=2]", "[] [] [2]");
      check("x", null, null, "QuorumConnectionThread-[myid=1]-4", "[] [] [1]");
      check("x", null, null, "ProcessThread(sid:3 cport:11222):", "[] [] [3]");
      check("Sending DIFF for peer sid: 2", null, null, "SyncThread:0", "[] [] [0, 2]");
      check("x", null, "1", "SendWorker:2", "[] [] [1, 2]");
      check("x", null, null, "QuorumConnectionReqThread-3", "[] [] [3]");
      // worker indexes and addresses in thread names are not server ids
      for (String thread : new String[] { "NIOWorkerThread-3", "CommitProcWorkThread-2",
            "NIOServerCxnFactory.SelectorThread-1", "main-SendThread(127.0.0.1:11222)",
            "NIOServerCxnFactory.AcceptThread:0.0.0.0/0.0.0.0:11222", "main" }) {
         check("x", null, null, thread, none);
      }
      if (failures > 0) {
         System.err.println("ZkIdsCheck: " + failures + " of " + checks + " checks failed");
         System.exit(1);
      }
      System.out.println("ZkIdsCheck: " + checks + " checks passed");
   }

   private static void check(String message, Throwable t, String mdcMyid, String thread, String expected) {
      checks++;
      List<String> texts = ZkIds.texts(message, t == null ? null : StackTraces.of(t));
      Map<String, Object> ids = ZkIds.extract(texts, mdcMyid, thread);
      String got = ids.get("session_ids") + " " + ids.get("zxids") + " " + ids.get("server_ids");
      if (!got.equals(expected)) {
         failures++;
         System.err.println("FAIL: " + message + " / thread " + thread + "\n  expected " + expected + "\n  got      "
               + got);
      }
   }
}
