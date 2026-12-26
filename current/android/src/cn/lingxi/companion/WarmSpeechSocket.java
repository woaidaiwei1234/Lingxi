package cn.lingxi.companion;

import okhttp3.*;
import okio.ByteString;

/** A speculative handshake only. No speech config or user text is sent until claimed. */
final class WarmSpeechSocket extends WebSocketListener {
    private WebSocket socket;
    private Response response;
    private WebSocketListener target;
    private boolean opened, unavailable;

    synchronized void bind(WebSocket value) {
        socket=value;
        if(unavailable)value.cancel();
    }
    synchronized WebSocket claim(WebSocketListener value) {
        if(unavailable||socket==null||target!=null)return null;
        target=value;
        if(opened)value.onOpen(socket,response);
        return socket;
    }
    synchronized void cancel() {
        unavailable=true;
        if(socket!=null)socket.cancel();
    }
    @Override public synchronized void onOpen(WebSocket ws,Response value) {
        socket=ws;
        if(unavailable){ws.cancel();return;}
        opened=true;response=value;
        if(target!=null)target.onOpen(ws,value);
    }
    @Override public synchronized void onMessage(WebSocket ws,String value) {
        if(target!=null)target.onMessage(ws,value);
        else { unavailable=true;ws.cancel(); }
    }
    @Override public synchronized void onMessage(WebSocket ws,ByteString value) {
        if(target!=null)target.onMessage(ws,value);
        else { unavailable=true;ws.cancel(); }
    }
    @Override public synchronized void onFailure(WebSocket ws,Throwable error,Response value) {
        unavailable=true;
        if(target!=null)target.onFailure(ws,error,value);
    }
    @Override public synchronized void onClosing(WebSocket ws,int code,String reason) {
        unavailable=true;
        if(target!=null)target.onClosing(ws,code,reason);
        else ws.close(code,reason);
    }
    @Override public synchronized void onClosed(WebSocket ws,int code,String reason) {
        unavailable=true;
        if(target!=null)target.onClosed(ws,code,reason);
    }
}
