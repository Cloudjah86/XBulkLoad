package io.github.cloudjah86.xbulkload.collector

object CollectorScripts {
    val HOOK_SCRIPT: String = """
        (function() {
          if (window.__xbHooked) return;
          window.__xbHooked = true;
          function isUserMedia(url) {
            try {
              return typeof url === 'string' && /\/i\/api\/graphql\/[^\/]+\/UserMedia(\?|$)/.test(url);
            } catch (e) { return false; }
          }
          function report(text) {
            try {
              if (window.XBulkBridge && window.XBulkBridge.onUserMedia && typeof text === 'string' && text.length > 0) {
                window.XBulkBridge.onUserMedia(text);
              }
            } catch (e) {}
          }
          var origFetch = window.fetch;
          if (origFetch) {
            window.fetch = function(input, init) {
              var url = typeof input === 'string' ? input : (input && input.url) || '';
              var promise = origFetch.apply(this, arguments);
              try {
                if (isUserMedia(url)) {
                  promise.then(function(response) {
                    try {
                      if (response && response.clone) {
                        response.clone().text().then(report).catch(function(){});
                      }
                    } catch (e) {}
                  }).catch(function(){});
                }
              } catch (e) {}
              return promise;
            };
          }
          var origOpen = XMLHttpRequest.prototype.open;
          var origSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function(method, url) {
            try { this.__xbUrl = url; } catch (e) {}
            return origOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function() {
            try {
              if (isUserMedia(this.__xbUrl)) {
                this.addEventListener('load', function() {
                  try {
                    if (typeof this.responseText === 'string') report(this.responseText);
                  } catch (e) {}
                });
              }
            } catch (e) {}
            return origSend.apply(this, arguments);
          };
        })();
    """.trimIndent()

    const val SCROLL_SCRIPT: String = """
        (function() {
          try {
            window.scrollBy(0, Math.max(window.innerHeight || 600, 600));
            var tweets = document.querySelectorAll('[data-testid="tweet"]');
            if (tweets && tweets.length > 0) {
              tweets[tweets.length - 1].scrollIntoView({ block: 'end' });
            }
          } catch (e) {}
        })();
    """

    const val READ_BODY_SCRIPT: String =
        "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 20000) : ''; })()"
}
