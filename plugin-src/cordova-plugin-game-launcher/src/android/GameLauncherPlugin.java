package com.lalskomputer.gamehub;

import android.content.Intent;

import org.apache.cordova.CallbackContext;
import org.apache.cordova.CordovaPlugin;
import org.json.JSONArray;
import org.json.JSONException;

public class GameLauncherPlugin extends CordovaPlugin {

    @Override
    public boolean execute(String action, JSONArray args, CallbackContext callbackContext) throws JSONException {
        if ("launch".equals(action)) {
            String gameId = args.getString(0);
            String gamePath = args.isNull(1) ? null : args.optString(1, null);

            Intent intent = new Intent(cordova.getActivity(), GameActivity.class);
            intent.putExtra(GameActivity.EXTRA_GAME_ID, gameId);
            if (gamePath != null) {
                intent.putExtra(GameActivity.EXTRA_GAME_PATH, gamePath);
            }
            cordova.getActivity().startActivity(intent);
            callbackContext.success();
            return true;
        }
        return false;
    }
}
