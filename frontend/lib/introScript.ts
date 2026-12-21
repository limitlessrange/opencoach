/**
 * The once-per-tab-session decision of the auth intro (docs/design/brand/login.md "When it plays"). A tiny synchronous
 * inline script, first in <body> (app/layout.tsx), so it runs before the first paint: when the flag is absent on an auth
 * page it sets the flag and adds `oc-intro` to <html>; auth.css animates only under that class. Without JS, with the flag
 * set or with blocked storage (any throw) the page keeps its resting CSS, which is the final state. The flag is set before
 * the class is added, so a storage that cannot write never plays an intro it could not remember. Only the pathname of
 * /login and /password counts, so a visit to another page first does not use the intro up. Plain ES5, no dependencies.
 */
export const INTRO_FLAG = "opencoach.introPlayed";
export const INTRO_CLASS = "oc-intro";

export const INTRO_SCRIPT =
  `(function(){try{var p=location.pathname;if(p!=="/login"&&p!=="/password")return;` +
  `var s=window.sessionStorage;if(s.getItem("${INTRO_FLAG}"))return;s.setItem("${INTRO_FLAG}","1");` +
  `document.documentElement.classList.add("${INTRO_CLASS}")}catch(e){}})();`;
