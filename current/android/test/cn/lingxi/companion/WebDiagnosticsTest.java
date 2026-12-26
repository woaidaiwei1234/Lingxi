package cn.lingxi.companion;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
public final class WebDiagnosticsTest{
 public static void main(String[]args)throws Exception{
  File directory=new File(args[0],"diagnostics-fixture");DiagLogger logger=new DiagLogger(directory);
  ExecutorService pool=Executors.newFixedThreadPool(4);List<Future<?>> jobs=new ArrayList<>();
  for(int i=0;i<100;i++)jobs.add(pool.submit(()->logger.webError("web","TypeError PRIVATE_USER_BODY token=VERY_SECRET","https://example/app.js:42:7?token=VERY_SECRET\nfull private stack")));
  for(Future<?> job:jobs)job.get();pool.shutdown();logger.error("WEB","SCRIPT_ERROR","");
  int lines=0;for(File f:directory.listFiles())for(String line:Files.readAllLines(f.toPath(),StandardCharsets.UTF_8)){
   lines++;if(line.contains("VERY_SECRET")||line.contains("PRIVATE")||line.contains("https")||line.contains("stack"))throw new AssertionError("private text logged");
   if(!line.contains("SCRIPT_ERROR")&&(!line.contains("TypeError")||!line.contains("source=app.js:42:7")))throw new AssertionError("missing diagnostics");
  }
  if(lines!=101)throw new AssertionError("lost/concurrent log records "+lines);
  System.out.println("PASS concurrent structured diagnostics, source extraction, untrusted text discarded, legacy record");
 }
}
