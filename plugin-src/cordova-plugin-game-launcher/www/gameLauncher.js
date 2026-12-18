var exec = require('cordova/exec');

module.exports = {
    /**
     * Membuka game di Activity native terpisah (GameActivity) lengkap dengan
     * asset server case-insensitive, layar error, dan shim Cordova.
     *
     * @param {string} gameId   id/folder game, misal "flappy-bird"
     * @param {string} gamePath path relatif ke index.html game di www,
     *                          misal "games/flappy-bird/index.html".
     *                          Kalau dikosongkan, default "games/<gameId>/index.html"
     * @param {function} success
     * @param {function} error
     */
    launch: function (gameId, gamePath, success, error) {
        exec(success, error, 'GameLauncher', 'launch', [gameId, gamePath || null]);
    }
};
