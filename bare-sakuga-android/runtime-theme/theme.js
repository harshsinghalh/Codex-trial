/* No JS bridge or network. The page gets only two visual booleans. */
(function(){
  const p=new URLSearchParams(location.search);
  document.documentElement.dataset.glass=p.get("glass")==="1"?"1":"0";
  document.documentElement.dataset.night=p.get("night")==="1"?"1":"0";
  document.documentElement.style.colorScheme=p.get("night")==="1"?"dark":"light";
})();
