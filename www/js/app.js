(function () {
  var grid = document.getElementById('gameGrid');
  var empty = document.getElementById('emptyState');
  var search = document.getElementById('searchInput');
  var shuffleBtn = document.getElementById('shuffleBtn');
  var toastEl = document.getElementById('toast');

  var allGames = [];

  function showToast(msg) {
    toastEl.textContent = msg;
    toastEl.classList.add('show');
    setTimeout(function () { toastEl.classList.remove('show'); }, 2400);
  }

  function launchGame(game) {
    if (window.cordova && window.cordova.plugins && window.cordova.plugins.gameLauncher) {
      window.cordova.plugins.gameLauncher.launch(game.id, game.path, function () {
        // sukses membuka GameActivity
      }, function (err) {
        showToast('Gagal membuka game: ' + err);
      });
    } else {
      // Mode preview di browser desktop (tanpa Cordova)
      window.location.href = game.path;
    }
  }

  function makeCard(game) {
    var card = document.createElement('div');
    card.className = 'game-card';
    card.onclick = function () { launchGame(game); };

    var thumb = document.createElement('div');
    thumb.className = 'game-thumb';
    thumb.style.background = game.icon ? '#1c1c2b' : (game.color || '#6c5ce7');

    if (game.icon) {
      var img = document.createElement('img');
      img.src = game.icon;
      img.alt = game.title;
      img.onerror = function () {
        img.remove();
        thumb.textContent = (game.title || '?').charAt(0).toUpperCase();
      };
      thumb.appendChild(img);
    } else {
      thumb.textContent = (game.title || '?').charAt(0).toUpperCase();
    }

    var title = document.createElement('div');
    title.className = 'game-title';
    title.textContent = game.title;

    card.appendChild(thumb);
    card.appendChild(title);
    return card;
  }

  function render(list) {
    grid.innerHTML = '';
    if (!list.length) {
      empty.style.display = 'block';
      return;
    }
    empty.style.display = 'none';
    var frag = document.createDocumentFragment();
    list.forEach(function (game) { frag.appendChild(makeCard(game)); });
    grid.appendChild(frag);
  }

  search.addEventListener('input', function () {
    var q = search.value.trim().toLowerCase();
    var filtered = !q ? allGames : allGames.filter(function (g) {
      return g.title.toLowerCase().indexOf(q) !== -1;
    });
    render(filtered);
  });

  shuffleBtn.addEventListener('click', function () {
    if (!allGames.length) {
      showToast('Belum ada game untuk dimainkan.');
      return;
    }
    launchGame(allGames[Math.floor(Math.random() * allGames.length)]);
  });

  fetch('js/games.json?_=' + Date.now())
    .then(function (r) { return r.json(); })
    .then(function (data) {
      allGames = Array.isArray(data) ? data : [];
      render(allGames);
    })
    .catch(function () {
      allGames = [];
      render(allGames);
    });

  document.addEventListener('deviceready', function () {
    console.log('[Lals Game Hub] Cordova siap di platform: ' + (window.cordova ? cordova.platformId : '?'));
  }, false);
})();
