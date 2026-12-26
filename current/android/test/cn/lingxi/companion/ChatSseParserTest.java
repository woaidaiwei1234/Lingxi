package cn.lingxi.companion;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CharacterCodingException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import com.sun.net.httpserver.HttpServer;

public final class ChatSseParserTest {
    static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static InputStream chunks(String text){return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)){
        public synchronized int read(byte[] b,int off,int len){return super.read(b,off,Math.min(len,1));}
    };}
    public static void main(String[] args)throws Exception {
        List<String> events=new ArrayList<>();
        ChatSseParser.read(chunks("\ufeff:ping\r\ndata: 你😀\r\ndata: 好\r\n\r\ndata:\n\ndata: tail\n\ndata: [DONE]\n\ndata: ignored\n\n"),()->false,events::add);
        require(events.equals(Arrays.asList("你😀\n好","tail")),"UTF8/multiline/empty/DONE framing: "+events);
        try{ChatSseParser.read(chunks("data: partial\n\n"),()->false,v->{});throw new AssertionError("truncated stream accepted");}catch(EOFException expected){}
        AtomicBoolean cancelled=new AtomicBoolean();AtomicInteger count=new AtomicInteger();
        try{ChatSseParser.read(chunks("data: one\n\ndata: two\n\ndata: [DONE]\n\n"),cancelled::get,v->{count.incrementAndGet();cancelled.set(true);});throw new AssertionError("cancel ignored");}catch(InterruptedIOException expected){}
        require(count.get()==1,"late event after cancellation");
        try{ChatSseParser.read(new ByteArrayInputStream(new byte[]{(byte)0xc3,0x28}),()->false,v->{});throw new AssertionError("bad UTF8 accepted");}catch(CharacterCodingException expected){}
        try{ChatSseParser.read(chunks("data: "+String.join("",Collections.nCopies(65537,"x"))),()->false,v->{});throw new AssertionError("unbounded line");}catch(IOException expected){}
        // Real loopback chunked HTTP: first delta must arrive while producer is
        // deliberately holding the rest of the response, not after full buffering.
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        CountDownLatch firstRead=new CountDownLatch(1);AtomicBoolean finished=new AtomicBoolean();
        server.createContext("/sse",exchange->{try{
            exchange.getResponseHeaders().set("Content-Type","text/event-stream; charset=utf-8");exchange.sendResponseHeaders(200,0);
            OutputStream out=exchange.getResponseBody();out.write("data: first\n\n".getBytes(StandardCharsets.UTF_8));out.flush();
            if(!firstRead.await(3,TimeUnit.SECONDS))throw new IOException("client buffered entire response");
            out.write("data: second\n\ndata: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));out.close();finished.set(true);
        }catch(Exception e){exchange.close();}});
        server.start();long start=System.nanoTime();long[] first={-1};List<String> live=new ArrayList<>();
        try(InputStream input=new URL("http://127.0.0.1:"+server.getAddress().getPort()+"/sse").openStream()){
            ChatSseParser.read(input,()->false,v->{if(live.isEmpty()){require(!finished.get(),"not incremental");first[0]=(System.nanoTime()-start)/1000000;firstRead.countDown();}live.add(v);});
        }finally{server.stop(0);}
        require(live.equals(Arrays.asList("first","second")),"HTTP event sequence");
        System.out.println("PASS SSE UTF8 byte fragments, multiline/CRLF/BOM, DONE, empty, EOF, cancel, bounds, live HTTP; fixture_first_delta_ms="+first[0]);
    }
}
