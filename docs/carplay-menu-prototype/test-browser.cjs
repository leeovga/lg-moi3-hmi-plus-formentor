/*
 * Optional browser integration test for this local static prototype:
 * npm install playwright in your development environment, and install a
 * compatible Chromium. Set CHROMIUM_PATH to an installed executable.
 * No external navigation; all interaction uses the local preview.
 */
const {chromium} = require("playwright");
const {pathToFileURL} = require("node:url");
const path=require("node:path");
const assert=require("node:assert/strict");
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH||undefined,headless:true});
  try {
    const page=await browser.newPage({viewport:{width:1280,height:800}});
    const errors=[],requests=[];
    page.on("pageerror",error=>errors.push(error.message));
    page.on("request",r=>{if(!r.url().startsWith("file:"))requests.push(r.url())});
    await page.goto(pathToFileURL(path.join(__dirname,"preview.html")).href);
    const text=async (id,expected)=>assert.equal((await page.locator("#"+id).innerText()).trim(),expected);
    const click=async id=>page.locator("#"+id).click();
    const enabled=async id=>page.locator("#"+id).isEnabled();
    await text("status","No disponible");
    assert.equal(await enabled("mainAction"),false);
    assert.equal(await page.locator("#armed").isChecked(),false);
    if(process.env.MENU_SCREENSHOT)await page.screenshot({path:process.env.MENU_SCREENSHOT,fullPage:true});
    await click("armed");assert.equal(await enabled("mainAction"),false);
    await page.locator("#fixture").selectOption("aa");
    assert.equal(await enabled("mainAction"),false);await text("activeSource","Android Auto (simulado)");
    await page.locator("#fixture").selectOption("compatible");
    assert.equal(await enabled("mainAction"),true);await click("mainAction");
    assert.equal(await page.locator("#confirm").isVisible(),true);await click("cancel");
    await text("status","Sin sesión");await click("mainAction");await click("confirmed");
    await text("status","Iniciando");assert.equal(await enabled("fixture"),false);
    await click("ready");await text("status","Preparado");await text("activeSource","Original (simulada)");
    await click("live");await text("status","Mapa activo");await text("activeSource","CarPlay (simulado)");
    if(process.env.MENU_LIVE_SCREENSHOT)await page.screenshot({path:process.env.MENU_LIVE_SCREENSHOT,fullPage:true});
    await click("diagnosticShortcut");
    assert.equal(await page.locator("#diag").isVisible(),true);
    assert.match(await page.locator("#events").innerText(),/Presentación simulada confirmada/);
    if(process.env.MENU_DIAG_SCREENSHOT)await page.screenshot({path:process.env.MENU_DIAG_SCREENSHOT,fullPage:true});
    await click("disconnect");await text("status","Restaurando");await click("fail");
    await text("status","Recuperación requerida");assert.equal(await enabled("fixture"),false);
    await click("tab-config");assert.equal(await enabled("mainAction"),false);
    await page.locator("#lang").selectOption("en");await text("status","Recovery required");
    assert.match(await page.locator("#config").innerText(),/Recovery has not been verified/);
    await click("resetSim");await text("status","Unavailable");
    assert.equal(await page.locator("#armed").isChecked(),false);
    await click("navBack");assert.equal(await page.locator("#navigationPage").isVisible(),true);
    await click("openMenu"); assert.equal(await page.locator("#config").isVisible(),true);
    await page.locator("#tab-config").press("ArrowRight");
    assert.equal(await page.locator("#diag").isVisible(),true);
    await page.locator("#tab-diag").press("ArrowLeft");
    assert.equal(await page.locator("#config").isVisible(),true);
    await page.setViewportSize({width:390,height:844});
    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
    assert.deepEqual(errors,[]);assert.deepEqual(requests,[]);
    console.log("PASS browser: default, blockers, confirmation/cancel, Ready/Live, diagnostic, disconnect/failure, locale, reset, navigation, keyboard, mobile overflow, zero network requests/errors.");
  } finally {await browser.close();}
})().catch(err=>{console.error(err);process.exitCode=1;});
