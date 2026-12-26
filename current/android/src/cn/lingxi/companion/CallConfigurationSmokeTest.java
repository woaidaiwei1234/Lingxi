package cn.lingxi.companion;

import android.app.Instrumentation;
import android.os.Bundle;
import java.io.IOException;
import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** The role card, incomplete cat turn and valid pair use only synthetic data. */
public final class CallConfigurationSmokeTest extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle output = new Bundle();
        ApiEngine api = null;
        try {
            api = new ApiEngine(getTargetContext(), () -> { throw new IOException("network forbidden"); }, true);
            JSONObject cards;
            try (InputStream in = getTargetContext().getAssets().open("private/character-runtime.json")) {
                cards = new JSONObject(ApiEngine.read(in, 160000));
            }
            String[] ids = {"cyannyan", "hiyori", "haru", "tororo", "oliya", "deepseek-chan"};
            int[] defaults = {3, 9, 14, -1, 14, 3};
            JSONObject speakers = new JSONObject();
            for (int i=0; i<ids.length; i++) {
                String id = ids[i];
                boolean cat = id.equals("tororo");
                JSONArray rows = new JSONArray().put(new JSONObject().put("role","user").put("content","测试上文"));
                JSONObject context = new JSONObject().put("include_context",true)
                    .put("memory","测试访客喜欢喝茶").put("messages",rows)
                    .put("voice",new JSONObject().put("profile","gentle").put("speed",1.2));
                JSONObject config = api.callConfiguration(id,context);
                require(config.getString("persona").startsWith(cards.getJSONObject(id).getString("prompt")),id+" role card");
                require(config.getString("persona").contains("测试访客"),id+" synthetic memory");
                require(config.getDouble("speed")==1.2,id+" requested speed");
                require(config.getInt("speaker") == (cat ? -1 : 14),id+" selected voice");
                JSONArray history = config.getJSONArray("history");
                if (cat) {
                    require(history.length()==0,"unpaired cat message must be dropped");
                    rows.put(new JSONObject().put("role","assistant").put("content","喵喵（茶在桌上。）"));
                    history = api.callConfiguration(id,context).getJSONArray("history");
                    require(history.length()==2,"complete cat pair");
                    JSONObject answer = new JSONObject(history.getJSONObject(1).getString("content"));
                    require("喵喵".equals(answer.getString("meow")) && "茶在桌上。".equals(answer.getString("translation")),"caption round trip");
                } else {
                    require(history.length()==1,id+" normal history");
                }
                require(history.getJSONObject(0).getString("content").equals("测试上文"),id+" user message");
                JSONObject excluded=api.callConfiguration(id,context.put("include_context",false));
                require(excluded.getJSONArray("history").length()==0 && !excluded.getString("persona").contains("测试访客"),id+" context off");
                require(api.callConfiguration(id).getInt("speaker")==defaults[i],id+" default speaker");
                speakers.put(id,defaults[i]);
            }
            output.putString("result",new JSONObject().put("speakers",speakers)
                .put("shortCatTurnDropped",true).put("completeCatPairRetained",true)
                .put("checkedMemoryAndHistorySwitch",true).put("checkedSelectionAndSpeed",true).toString());
        } catch (Throwable e) {
            output.putString("error",e.getClass().getSimpleName()+": "+e.getMessage());
        } finally { if(api!=null)api.close(); }
        finish(output.containsKey("error") ? 1 : 0,output);
    }
    private static void require(boolean ok, String name) throws Exception { if (!ok) throw new Exception(name); }
}
