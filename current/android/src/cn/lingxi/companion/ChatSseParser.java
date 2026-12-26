package cn.lingxi.companion;

import java.io.*;
import java.nio.charset.*;
import java.util.function.BooleanSupplier;

/** Bounded SSE framing over a live input stream. JSON interpretation belongs to ApiEngine. */
final class ChatSseParser {
    interface Sink { void data(String value) throws Exception; }
    static void read(InputStream input, BooleanSupplier cancelled, Sink sink) throws Exception {
        Reader reader=new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT));
        StringBuilder line=new StringBuilder(),event=new StringBuilder();
        int total=0;boolean first=true,afterCr=false;
        for(;;){
            check(cancelled);
            int c=reader.read();
            if(c<0){
                if(line.length()>0)field(line,event);
                if(event.length()>0&&dispatch(event,cancelled,sink))return;
                throw new EOFException("stream_missing_done");
            }
            if(++total>1048576)throw new IOException("stream_size_limit");
            if(first){first=false;if(c==0xfeff)continue;}
            if(afterCr){afterCr=false;if(c=='\n')continue;}
            if(c=='\r'||c=='\n'){
                afterCr=c=='\r';
                if(line.length()==0){if(dispatch(event,cancelled,sink))return;}
                else field(line,event);
                line.setLength(0);
            }else{
                if(line.length()>=65536)throw new IOException("stream_line_limit");
                line.append((char)c);
            }
        }
    }
    private static void check(BooleanSupplier cancelled)throws InterruptedIOException {
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("cancelled");
    }
    private static void field(StringBuilder line,StringBuilder event)throws IOException {
        String value=line.toString();int colon=value.indexOf(':');
        String name=colon<0?value:value.substring(0,colon);
        if(!"data".equals(name))return;
        String data=colon<0?"":value.substring(colon+1);if(data.startsWith(" "))data=data.substring(1);
        if(event.length()+data.length()+1>131072)throw new IOException("stream_event_limit");
        event.append(data).append('\n');
    }
    private static boolean dispatch(StringBuilder event,BooleanSupplier cancelled,Sink sink)throws Exception {
        if(event.length()==0)return false;
        String data=event.substring(0,event.length()-1);event.setLength(0);check(cancelled);
        if("[DONE]".equals(data.trim()))return true;
        if(!data.trim().isEmpty())sink.data(data);
        return false;
    }
}
