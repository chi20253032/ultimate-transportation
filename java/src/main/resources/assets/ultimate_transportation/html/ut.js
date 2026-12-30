/*
 * ULTIMATE TRANSPORTATION — Web UI bridge (improvement session 3, team N).
 *
 * Loaded by every UT web page. The Java side (UtCefEngine, the mod's
 * built-in JCEF backend) talks to the page in two directions:
 *
 *   Java -> JS : window.UT.onData(<json object>) is called with the
 *                latest game state for the page. Pages register their
 *                renderer with UT.onPageReady(fn); data that arrives
 *                before the page is ready is buffered and delivered
 *                once, in order.
 *   JS -> Java : UT.send({type:'action', action:'...', target:'...',
 *                text:'...', index:-1}) forwards a user action through
 *                window.cefQuery (JCEF message router, registered by
 *                UtCefEngine). The Java side translates it into the
 *                mod's normal client->server payloads; the server
 *                stays authoritative for everything.
 *
 * When the page is opened outside the game (plain browser preview),
 * window.cefQuery is absent and UT.send simply logs — handy for
 * checking layout without launching Minecraft.
 */
window.UT = (function () {
    var dataHandler = null;
    var buffered = null;

    function send(obj) {
        var req;
        try { req = JSON.stringify(obj); } catch (e) { return; }
        if (window.cefQuery) {
            window.cefQuery({
                request: req,
                onSuccess: function () {},
                onFailure: function () {}
            });
        } else if (window.console) {
            console.log('[UT] send (no bridge): ' + req);
        }
    }

    function action(action, target, text, index) {
        send({
            type: 'action',
            action: action || '',
            target: target || '',
            text: text || '',
            index: (typeof index === 'number') ? index : -1
        });
    }

    function onData(d) {
        if (typeof d === 'string') {
            try { d = JSON.parse(d); } catch (e) { return; }
        }
        if (dataHandler) dataHandler(d);
        else buffered = d;
    }

    function onPageReady(handler) {
        dataHandler = handler;
        if (buffered) {
            var b = buffered;
            buffered = null;
            handler(b);
        }
        send({ type: 'ready' });
    }

    function el(id) { return document.getElementById(id); }

    function esc(s) {
        return String(s == null ? '' : s)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;')
            .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    }

    return {
        send: send,
        action: action,
        onData: onData,
        onPageReady: onPageReady,
        el: el,
        esc: esc
    };
})();
