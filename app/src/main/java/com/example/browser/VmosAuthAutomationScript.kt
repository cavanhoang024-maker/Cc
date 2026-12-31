package com.example.browser

import android.webkit.WebView
import com.example.domain.DomainLockPolicy
import org.json.JSONObject

data class FillOtpResult(
    val ok: Boolean,
    val actualText: String,
    val strategyUsed: String,
)

/**
 * Origin-checked JavaScript automation & Shadow-DOM signal bridge tailored for VMOS Cloud:
 * - Email input: div.el-input__wrapper input.el-input__inner
 * - Login button: button.el-button.el-button--primary.el-button--large
 * - Send code link: div.countdown a.el-link
 * - Countdown timer: div.countdown span.hl (e.g. "55s")
 * - Error toast: visible div.el-message.el-message--error[role="alert"]
 * - OTP cells: div.code-cells span.code-cell (6 cells)
 * - Captcha evidence: vendor selectors, iframes, slider/canvas, high-z overlays, keywords, open Shadow DOM
 */
object VmosAuthAutomationScript {

    fun inspectDom(
        webView: WebView,
        onResult: (AuthDomSnapshot) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(AuthDomSnapshot(isVmosOrigin = false))
            return
        }

        val js = """
            (function() {
              var spotlightOn = document.documentElement && document.documentElement.getAttribute('data-vmos-spotlight') === '1';
              function isVisible(el) {
                if (!el) return false;
                var style = window.getComputedStyle(el);
                if (!style || style.display === 'none' || parseFloat(style.opacity || '1') <= 0.05) {
                  return false;
                }
                // When our own CAPTCHA spotlight CSS hides background nodes via visibility:hidden,
                // keep VMOS countdown/error/code-cells detectable unless explicitly hidden inline.
                if (style.visibility === 'hidden') {
                  if (!spotlightOn) return false;
                  if (el.style && el.style.visibility === 'hidden') return false;
                }
                var rect = el.getBoundingClientRect();
                return rect.width > 1 && rect.height > 1;
              }

              // Collect document + open Shadow DOM roots (bounded depth & count for speed)
              var roots = [document];
              var shadowRootsScanned = 0;
              function collectShadowRoots(root, depth) {
                if (depth > 2 || roots.length > 6) return;
                var all;
                try { all = root.querySelectorAll('*'); } catch (e) { return; }
                var limit = Math.min(all.length, 160);
                for (var i = 0; i < limit; i++) {
                  var sr = all[i].shadowRoot;
                  if (sr && roots.indexOf(sr) === -1) {
                    roots.push(sr);
                    shadowRootsScanned++;
                    collectShadowRoots(sr, depth + 1);
                  }
                }
              }
              collectShadowRoots(document, 0);

              function queryAllAcrossRoots(selector) {
                var out = [];
                for (var r = 0; r < roots.length; r++) {
                  try {
                    var found = roots[r].querySelectorAll(selector);
                    for (var i = 0; i < found.length; i++) out.push(found[i]);
                  } catch (e) {}
                }
                return out;
              }

              function findEmailInput() {
                var inputs = queryAllAcrossRoots('div.el-input__wrapper input.el-input__inner, input');
                var exact = inputs.find(function(el) {
                  if (!isVisible(el) || el.disabled || el.readOnly) return false;
                  var ph = (el.placeholder || '').toLowerCase();
                  return ph.indexOf('địa chỉ email') !== -1 || ph.indexOf('nhập email') !== -1 ||
                         ph.indexOf('enter your email') !== -1 || ph.indexOf('email address') !== -1 ||
                         ph.indexOf('邮箱') !== -1;
                });
                if (exact) return exact;
                exact = inputs.find(function(el) {
                  return isVisible(el) && !el.disabled && !el.readOnly && (el.type || '').toLowerCase() === 'email';
                });
                if (exact) return exact;
                return inputs.find(function(el) {
                  if (!isVisible(el) || el.disabled || el.readOnly) return false;
                  var t = (el.type || 'text').toLowerCase();
                  if (t !== 'text' && t !== 'email') return false;
                  var hint = [el.name, el.id, el.placeholder, el.getAttribute('aria-label')].filter(Boolean).join(' ').toLowerCase();
                  return hint.indexOf('mail') !== -1 || hint.indexOf('email') !== -1;
                }) || null;
              }

              function findPrimaryLoginBtn() {
                var btns = queryAllAcrossRoots('button.el-button.el-button--primary.el-button--large, button.el-button--primary, button');
                return btns.find(function(b) {
                  if (!isVisible(b)) return false;
                  var txt = (b.innerText || b.textContent || '').trim().toLowerCase();
                  return txt.indexOf('đăng nhập') !== -1 || txt.indexOf('đăng ký') !== -1 ||
                         txt.indexOf('log in') !== -1 || txt.indexOf('login') !== -1 ||
                         txt.indexOf('sign in') !== -1 || txt.indexOf('sign up') !== -1 ||
                         txt.indexOf('登录') !== -1 || txt.indexOf('注册') !== -1;
                }) || null;
              }

              function findSendCodeLink() {
                var links = queryAllAcrossRoots('div.countdown a.el-link, a.el-link, button');
                return links.find(function(el) {
                  if (!isVisible(el)) return false;
                  var txt = (el.innerText || el.textContent || '').trim().toLowerCase();
                  return txt.indexOf('nhận mã xác minh') !== -1 || txt.indexOf('gửi lại') !== -1 ||
                         txt.indexOf('get code') !== -1 || txt.indexOf('send code') !== -1 ||
                         txt.indexOf('resend') !== -1 || txt.indexOf('get verification') !== -1 ||
                         txt.indexOf('获取验证码') !== -1 || txt.indexOf('重新发送') !== -1;
                }) || null;
              }

              function readCountdown() {
                var box = document.querySelector('div.countdown');
                if (!box || !isVisible(box)) {
                  return { seconds: null, sent: false };
                }
                var fullText = (box.innerText || box.textContent || '').toLowerCase();
                var hl = box.querySelector('span.hl');
                var hlText = hl ? ((hl.innerText || hl.textContent || '').trim()) : '';
                var m = hlText.match(/(\d{1,2})\s*s/i) || fullText.match(/(\d{1,2})\s*s\b/i);
                var secs = m ? parseInt(m[1], 10) : null;
                if (secs !== null && (isNaN(secs) || secs < 1 || secs > 60)) {
                  secs = null;
                }
                var sent = fullText.indexOf('đã gửi') !== -1 || fullText.indexOf('sent') !== -1 ||
                           fullText.indexOf('已发送') !== -1 || (secs !== null && secs >= 1 && secs <= 60);
                return { seconds: secs, sent: sent };
              }

              function analyzeCaptchaSignals() {
                var vendorRules = [
                  { sel: '.geetest_panel, .geetest_box_wrap, .geetest_window, .geetest_widget, .geetest_popup', provider: 'GeeTest', kind: 'SLIDER' },
                  { sel: '.nc_wrapper, #nc_1_wrapper, .aliyun-captcha, #aliyunCaptcha-window-popup, [id*="aliyunCaptcha"]', provider: 'Aliyun', kind: 'SLIDER' },
                  { sel: '.tcaptcha-transform, #tcaptcha_transform, [id*="tcaptcha"], .tc-drag', provider: 'Tencent', kind: 'SLIDER' },
                  { sel: '.yidun_popup, .yidun_modal, .yidun_slider, .yidun_panel', provider: 'Yidun', kind: 'SLIDER' },
                  { sel: '.secsdk-captcha-drag-wrapper, .captcha_verify_container, #captcha_container, [class*="secsdk-captcha"]', provider: 'ByteDance', kind: 'SLIDER' },
                  { sel: '.cf-turnstile, [data-sitekey][class*="turnstile"]', provider: 'Turnstile', kind: 'CHECKBOX' },
                  { sel: '.h-captcha, [data-hcaptcha-response]', provider: 'hCaptcha', kind: 'CHECKBOX' },
                  { sel: '.g-recaptcha, [data-recaptcha-id]', provider: 'reCAPTCHA', kind: 'CHECKBOX' },
                  { sel: '#arkose-enforcement, [data-arkose], .fc-token', provider: 'Arkose', kind: 'ROTATE' },
                  { sel: '.verifybox, .verify-mask, [class*="captcha-modal"], [class*="captcha-dialog"], [class*="captcha-wrap"], [class*="verify-wrap"]', provider: '', kind: 'UNKNOWN' }
                ];
                var vendorMatched = false;
                var provider = '';
                var kind = 'NONE';
                var bestArea = 0;

                function consider(pr, kd, area) {
                  if (!area || area <= 0) area = 1;
                  if (area >= bestArea) {
                    bestArea = area;
                    if (pr) provider = pr;
                    if (kd && kd !== 'NONE' && (kd !== 'UNKNOWN' || kind === 'NONE')) kind = kd;
                  }
                }

                for (var i = 0; i < vendorRules.length; i++) {
                  var rule = vendorRules[i];
                  var nodes = queryAllAcrossRoots(rule.sel);
                  for (var j = 0; j < nodes.length; j++) {
                    var n = nodes[j];
                    if (!isVisible(n)) continue;
                    var r = n.getBoundingClientRect();
                    if (r.width >= 90 && r.height >= 36) {
                      vendorMatched = true;
                      var detectedKind = rule.kind;
                      var subCls = ((n.className || '') + ' ' + (n.id || '')).toLowerCase();
                      var subTxt = (n.innerText || '').toLowerCase();
                      if (subCls.indexOf('rotate') !== -1 || subTxt.indexOf('xoay') !== -1 || subTxt.indexOf('rotate') !== -1 || subTxt.indexOf('旋转') !== -1) {
                        detectedKind = 'ROTATE';
                      } else if (subCls.indexOf('point') !== -1 || subCls.indexOf('click') !== -1 || subCls.indexOf('icon') !== -1 || subTxt.indexOf('chọn tất cả') !== -1 || subTxt.indexOf('select all') !== -1 || subTxt.indexOf('依次点击') !== -1) {
                        detectedKind = 'IMAGE_GRID';
                      } else if (n.querySelector('input[type="text"], input[type="number"]')) {
                        detectedKind = 'TEXT_INPUT';
                      }
                      consider(rule.provider, detectedKind, r.width * r.height);
                    }
                  }
                }

                // Iframe check across document + shadow roots (bframe/popup prioritized over anchor checkbox)
                var iframes = queryAllAcrossRoots('iframe');
                var iframeMatched = false;
                for (var k = 0; k < iframes.length; k++) {
                  var f = iframes[k];
                  if (!isVisible(f)) continue;
                  var fr = f.getBoundingClientRect();
                  var sig = ((f.src || '') + ' ' + (f.title || '') + ' ' + (f.id || '') + ' ' + (f.className || '')).toLowerCase();
                  if (fr.width >= 90 && fr.height >= 40) {
                    var isCapIframe = sig.indexOf('captcha') !== -1 || sig.indexOf('turnstile') !== -1 ||
                      sig.indexOf('recaptcha') !== -1 || sig.indexOf('hcaptcha') !== -1 ||
                      sig.indexOf('geetest') !== -1 || sig.indexOf('alicdn') !== -1 ||
                      sig.indexOf('yidun') !== -1 || sig.indexOf('verify') !== -1 ||
                      sig.indexOf('arkose') !== -1 || sig.indexOf('funcaptcha') !== -1 ||
                      sig.indexOf('captcha-delivery') !== -1 || sig.indexOf('datadome') !== -1 ||
                      sig.indexOf('tcaptcha') !== -1 || sig.indexOf('secsdk') !== -1;
                    if (isCapIframe) {
                      iframeMatched = true;
                      var ipr = provider;
                      var ikd = 'UNKNOWN';
                      if (sig.indexOf('recaptcha') !== -1) {
                        ipr = 'reCAPTCHA';
                        ikd = (sig.indexOf('bframe') !== -1 || fr.height >= 260) ? 'IMAGE_GRID' : 'CHECKBOX';
                      } else if (sig.indexOf('hcaptcha') !== -1) {
                        ipr = 'hCaptcha';
                        ikd = (sig.indexOf('challenge') !== -1 || fr.height >= 240) ? 'IMAGE_GRID' : 'CHECKBOX';
                      } else if (sig.indexOf('turnstile') !== -1) {
                        ipr = 'Turnstile';
                        ikd = 'CHECKBOX';
                      } else if (sig.indexOf('arkose') !== -1 || sig.indexOf('funcaptcha') !== -1) {
                        ipr = 'Arkose';
                        ikd = 'ROTATE';
                      } else if (sig.indexOf('datadome') !== -1 || sig.indexOf('captcha-delivery') !== -1) {
                        ipr = 'DataDome';
                        ikd = 'SLIDER';
                      } else if (sig.indexOf('geetest') !== -1) {
                        ipr = 'GeeTest';
                        ikd = fr.height >= 260 ? 'IMAGE_GRID' : 'SLIDER';
                      } else if (sig.indexOf('alicdn') !== -1) {
                        ipr = 'Aliyun';
                        ikd = 'SLIDER';
                      } else if (sig.indexOf('tcaptcha') !== -1) {
                        ipr = 'Tencent';
                        ikd = 'SLIDER';
                      } else if (sig.indexOf('yidun') !== -1) {
                        ipr = 'Yidun';
                        ikd = 'SLIDER';
                      } else if (sig.indexOf('secsdk') !== -1) {
                        ipr = 'ByteDance';
                        ikd = 'SLIDER';
                      }
                      var weightArea = fr.width * fr.height * (sig.indexOf('bframe') !== -1 || sig.indexOf('challenge') !== -1 ? 1.5 : 1.0);
                      consider(ipr, ikd, weightArea);
                    }
                  }
                }

                // High z-index overlays & slider/rotate/grid/text structural detection
                var highZCount = 0;
                var sliderCanvasMatched = false;
                var keywordMatched = false;
                var expiredText = '';
                var spinnerVisible = false;

                var overlays = queryAllAcrossRoots('div, section, aside');
                var maxScan = Math.min(overlays.length, 180);
                var kwList = [
                  'kéo thanh trượt', 'kéo để xác minh', 'ghép hình', 'xác minh bảo mật', 'xoay hình', 'chọn tất cả hình', 'nhập mã xác minh',
                  'slide to verify', 'drag the slider', 'complete the puzzle', 'security verification', 'select all images', 'rotate the image', 'verify you are human',
                  '拖动滑块', '向右滑动', '安全验证', '点击完成验证', '旋转图片', '依次点击', '输入验证码'
                ];
                var expList = ['hết hạn', 'quá thời gian', 'expired', 'timed out', '已过期', '验证超时'];

                for (var m = 0; m < maxScan; m++) {
                  var el = overlays[m];
                  if (!isVisible(el)) continue;
                  var cs = window.getComputedStyle(el);
                  var pos = cs.position;
                  var z = parseInt(cs.zIndex || '0', 10);
                  var isOverlay = (pos === 'fixed' || pos === 'absolute') && !isNaN(z) && z >= 999;
                  if (isOverlay) {
                    var rect = el.getBoundingClientRect();
                    if (rect.width >= 160 && rect.height >= 80) {
                      highZCount++;
                      var hasCanvas = !!el.querySelector('canvas');
                      var hasSlider = !!el.querySelector('[role="slider"], [class*="slider"], [class*="drag"], [class*="btn_slide"]');
                      var hasTextInput = !!el.querySelector('input[type="text"], input[type="number"]');
                      if (!sliderCanvasMatched && hasCanvas && hasSlider) {
                        sliderCanvasMatched = true;
                        consider(provider, 'SLIDER', rect.width * rect.height);
                      }
                      var txt = (el.innerText || '').trim().toLowerCase();
                      if (txt.length > 0 && txt.length < 400) {
                        if (!keywordMatched) {
                          for (var a = 0; a < kwList.length; a++) {
                            if (txt.indexOf(kwList[a]) !== -1) { keywordMatched = true; break; }
                          }
                        }
                        if (txt.indexOf('xoay') !== -1 || txt.indexOf('rotate') !== -1 || txt.indexOf('旋转') !== -1) {
                          consider(provider, 'ROTATE', rect.width * rect.height);
                        } else if (txt.indexOf('chọn tất cả') !== -1 || txt.indexOf('select all') !== -1 || txt.indexOf('依次点击') !== -1) {
                          consider(provider, 'IMAGE_GRID', rect.width * rect.height);
                        } else if (hasTextInput && (txt.indexOf('mã') !== -1 || txt.indexOf('code') !== -1 || txt.indexOf('captcha') !== -1 || txt.indexOf('验证码') !== -1)) {
                          consider(provider, 'TEXT_INPUT', rect.width * rect.height);
                        } else if (txt.indexOf('kéo') !== -1 || txt.indexOf('slide') !== -1 || txt.indexOf('drag') !== -1 || txt.indexOf('滑块') !== -1) {
                          consider(provider, 'SLIDER', rect.width * rect.height);
                        }
                        if (!expiredText) {
                          for (var b = 0; b < expList.length; b++) {
                            if (txt.indexOf(expList[b]) !== -1) { expiredText = txt.slice(0, 80); break; }
                          }
                        }
                      }
                      if (!spinnerVisible && el.querySelector('.el-loading-spinner, [class*="loading"], [class*="spinner"]')) {
                        spinnerVisible = true;
                      }
                    }
                  }
                }

                // Also detect global loading overlay inside captcha widget
                if (!spinnerVisible) {
                  var loaders = queryAllAcrossRoots('.geetest_loading, .nc_loading, .aliyun-captcha-loading, .el-loading-mask');
                  for (var l = 0; l < loaders.length; l++) {
                    if (isVisible(loaders[l])) { spinnerVisible = true; break; }
                  }
                }

                if ((vendorMatched || iframeMatched || sliderCanvasMatched) && kind === 'NONE') {
                  kind = sliderCanvasMatched ? 'SLIDER' : 'UNKNOWN';
                }

                return {
                  vendor: vendorMatched,
                  iframe: iframeMatched,
                  sliderCanvas: sliderCanvasMatched,
                  highZCount: highZCount,
                  keyword: keywordMatched,
                  expiredText: expiredText,
                  spinner: spinnerVisible,
                  kind: kind,
                  provider: provider
                };
              }

              function readVisibleError() {
                var msgs = queryAllAcrossRoots('div.el-message.el-message--error[role="alert"], div.el-message--error, [role="alert"].el-message--error');
                for (var i = msgs.length - 1; i >= 0; i--) {
                  var el = msgs[i];
                  if (isVisible(el)) {
                    var contentEl = el.querySelector('.el-message__content') || el;
                    var text = (contentEl.innerText || contentEl.textContent || '').trim();
                    if (text.length > 0) {
                      return { text: text, key: (el.id || '') + '|' + text };
                    }
                  }
                }
                return { text: '', key: '' };
              }

              function readCodeCells() {
                var container = document.querySelector('div.code-cells');
                if (!container) {
                  return { exists: false, count: 0, text: '' };
                }
                var cells = Array.from(container.querySelectorAll('span.code-cell'));
                var txt = cells.map(function(c) { return (c.innerText || c.textContent || '').trim(); }).join('');
                return { exists: isVisible(container) || cells.length > 0, count: cells.length, text: txt };
              }

              var emailEl = findEmailInput();
              var loginBtn = findPrimaryLoginBtn();
              var sendLink = findSendCodeLink();
              var cd = readCountdown();
              var cap = analyzeCaptchaSignals();
              var err = readVisibleError();
              var cc = readCodeCells();

              return JSON.stringify({
                hasEmailInput: !!emailEl,
                emailValue: emailEl ? (emailEl.value || '') : '',
                hasPrimaryBtn: !!loginBtn,
                primaryBtnDisabled: loginBtn ? (loginBtn.disabled || loginBtn.getAttribute('aria-disabled') === 'true' || loginBtn.classList.contains('is-disabled')) : false,
                hasSendCodeLink: !!sendLink,
                sendCodeDisabled: sendLink ? (sendLink.disabled || sendLink.getAttribute('aria-disabled') === 'true' || sendLink.classList.contains('is-disabled')) : false,
                countdownSeconds: cd.seconds,
                countdownSentDetected: cd.sent,
                captchaVisible: cap.vendor || cap.iframe || cap.sliderCanvas,
                vendorCaptchaMatched: cap.vendor,
                captchaIframeMatched: cap.iframe,
                sliderCanvasMatched: cap.sliderCanvas,
                highZOverlayCount: cap.highZCount,
                captchaKeywordMatched: cap.keyword,
                captchaExpiredText: cap.expiredText,
                loadingSpinnerVisible: cap.spinner,
                shadowRootsScanned: shadowRootsScanned,
                captchaKind: cap.kind,
                captchaProvider: cap.provider,
                visibleErrorText: err.text,
                visibleErrorKey: err.key,
                hasCodeCells: cc.exists,
                codeCellsCount: cc.count,
                codeCellsText: cc.text
              });
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            onResult(parseSnapshotJson(raw))
        }
    }

    fun fillEmailAndVerify(
        webView: WebView,
        email: String,
        onResult: (ok: Boolean, actualValue: String) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(false, "")
            return
        }
        val escapedEmail = JSONObject.quote(email)
        val js = """
            (function() {
              function isVisible(el) {
                if (!el || el.disabled || el.readOnly) return false;
                var s = window.getComputedStyle(el);
                if (s.display === 'none' || s.visibility === 'hidden') return false;
                var r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0;
              }
              function setNativeValue(el, val) {
                var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                if (setter) setter.call(el, val); else el.value = val;
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
              }
              var inputs = Array.from(document.querySelectorAll('div.el-input__wrapper input.el-input__inner, input'));
              var target = inputs.find(function(el) {
                if (!isVisible(el)) return false;
                var ph = (el.placeholder || '').toLowerCase();
                return ph.indexOf('địa chỉ email') !== -1 || ph.indexOf('nhập email') !== -1 ||
                       ph.indexOf('enter your email') !== -1 || ph.indexOf('email address') !== -1 ||
                       ph.indexOf('邮箱') !== -1;
              }) || inputs.find(function(el) {
                return isVisible(el) && (el.type || '').toLowerCase() === 'email';
              }) || inputs.find(function(el) {
                if (!isVisible(el)) return false;
                var t = (el.type || 'text').toLowerCase();
                if (t !== 'text') return false;
                var hint = [el.name, el.id, el.placeholder, el.getAttribute('aria-label')].filter(Boolean).join(' ').toLowerCase();
                return hint.indexOf('mail') !== -1 || hint.indexOf('email') !== -1;
              });
              if (!target) return JSON.stringify({ ok: false, val: '' });
              target.focus();
              setNativeValue(target, $escapedEmail);
              target.dispatchEvent(new Event('blur', { bubbles: true }));
              var actual = (target.value || '').trim();
              return JSON.stringify({ ok: actual === $escapedEmail, val: actual });
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            val obj = decodeJsJsonString(raw)
            onResult(obj?.optBoolean("ok", false) == true, obj?.optString("val").orEmpty())
        }
    }

    fun clickPrimaryLoginButton(
        webView: WebView,
        onResult: (clicked: Boolean) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(false)
            return
        }
        val js = """
            (function() {
              function isVisible(el) {
                if (!el) return false;
                var s = window.getComputedStyle(el);
                if (s.display === 'none' || s.visibility === 'hidden') return false;
                var r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0;
              }
              var btns = Array.from(document.querySelectorAll('button.el-button.el-button--primary.el-button--large, button.el-button--primary, button'));
              var target = btns.find(function(b) {
                if (!isVisible(b) || b.disabled || b.getAttribute('aria-disabled') === 'true') return false;
                var txt = (b.innerText || b.textContent || '').trim().toLowerCase();
                return txt.indexOf('đăng nhập') !== -1 || txt.indexOf('đăng ký') !== -1 ||
                       txt.indexOf('log in') !== -1 || txt.indexOf('login') !== -1 ||
                       txt.indexOf('sign in') !== -1 || txt.indexOf('sign up') !== -1 ||
                       txt.indexOf('登录') !== -1 || txt.indexOf('注册') !== -1;
              });
              if (!target) return 'NOT_FOUND';
              target.click();
              return 'CLICKED';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            onResult(raw?.trim('"') == "CLICKED")
        }
    }

    fun clickSendCodeLink(
        webView: WebView,
        onResult: (clicked: Boolean) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(false)
            return
        }
        val js = """
            (function() {
              function isVisible(el) {
                if (!el) return false;
                var s = window.getComputedStyle(el);
                if (s.display === 'none' || s.visibility === 'hidden') return false;
                var r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0;
              }
              var links = Array.from(document.querySelectorAll('div.countdown a.el-link, a.el-link, button'));
              var target = links.find(function(el) {
                if (!isVisible(el)) return false;
                if (el.disabled || el.getAttribute('aria-disabled') === 'true' || el.classList.contains('is-disabled')) return false;
                var txt = (el.innerText || el.textContent || '').trim().toLowerCase();
                return txt.indexOf('nhận mã xác minh') !== -1 || txt.indexOf('gửi lại') !== -1 ||
                       txt.indexOf('get code') !== -1 || txt.indexOf('send code') !== -1 ||
                       txt.indexOf('resend') !== -1 || txt.indexOf('get verification') !== -1 ||
                       txt.indexOf('获取验证码') !== -1 || txt.indexOf('重新发送') !== -1;
              });
              if (!target) return 'NOT_AVAILABLE';
              target.click();
              return 'CLICKED';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            onResult(raw?.trim('"') == "CLICKED")
        }
    }

    fun fillOtpIntoCodeCells(
        webView: WebView,
        otp: String,
        onResult: (FillOtpResult) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(FillOtpResult(false, "", "BLOCKED_ORIGIN"))
            return
        }
        val cleanOtp = otp.filter { it.isDigit() }.take(6)
        val escapedOtp = JSONObject.quote(cleanOtp)

        val js = """
            (function() {
              var code = $escapedOtp;
              var cellsContainer = document.querySelector('div.code-cells');
              function readCells() {
                if (!cellsContainer) return '';
                return Array.from(cellsContainer.querySelectorAll('span.code-cell'))
                  .map(function(c) { return (c.innerText || c.textContent || '').trim(); })
                  .join('')
                  .replace(/\D/g, '');
              }
              function setNativeValue(el, val) {
                var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                if (setter) setter.call(el, val); else el.value = val;
                el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
                el.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, key: val.slice(-1) || '' }));
              }
              function findBackingInput() {
                if (cellsContainer && cellsContainer.parentElement) {
                  var near = cellsContainer.parentElement.querySelector('input');
                  if (near) return near;
                  if (cellsContainer.parentElement.parentElement) {
                    var near2 = cellsContainer.parentElement.parentElement.querySelector('input[maxlength="6"], input[autocomplete="one-time-code"], input[inputmode="numeric"], input');
                    if (near2) return near2;
                  }
                }
                return document.querySelector('input[autocomplete="one-time-code"], input[maxlength="6"], input[inputmode="numeric"]') || null;
              }

              var inputEl = findBackingInput();
              var strategy = 'NONE';
              if (inputEl) {
                strategy = 'NATIVE_INPUT';
                inputEl.focus();
                setNativeValue(inputEl, code);
                var current = readCells();
                if (current === code) {
                  return JSON.stringify({ ok: true, actual: current, strategy: strategy });
                }
                try {
                  strategy = 'PASTE_EVENT';
                  var dt = new DataTransfer();
                  dt.setData('text/plain', code);
                  inputEl.dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true }));
                } catch (e) {}
                current = readCells();
                if (current === code) {
                  return JSON.stringify({ ok: true, actual: current, strategy: strategy });
                }
                strategy = 'KEY_SEQUENCE';
                setNativeValue(inputEl, '');
                var acc = '';
                for (var i = 0; i < code.length; i++) {
                  var ch = code[i];
                  acc += ch;
                  inputEl.dispatchEvent(new KeyboardEvent('keydown', { key: ch, code: 'Digit' + ch, bubbles: true }));
                  setNativeValue(inputEl, acc);
                  inputEl.dispatchEvent(new KeyboardEvent('keyup', { key: ch, code: 'Digit' + ch, bubbles: true }));
                }
                current = readCells();
                if (current === code || (inputEl.value || '').replace(/\D/g, '') === code) {
                  return JSON.stringify({ ok: true, actual: current || code, strategy: strategy });
                }
              }

              var cellInputs = cellsContainer ? Array.from(cellsContainer.querySelectorAll('input')) : [];
              if (cellInputs.length >= code.length) {
                strategy = 'INDIVIDUAL_INPUTS';
                for (var k = 0; k < code.length; k++) {
                  cellInputs[k].focus();
                  setNativeValue(cellInputs[k], code[k]);
                }
                return JSON.stringify({ ok: true, actual: code, strategy: strategy });
              }

              return JSON.stringify({ ok: false, actual: readCells(), strategy: strategy });
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            val obj = decodeJsJsonString(raw)
            if (obj == null) {
                onResult(FillOtpResult(false, "", "PARSE_ERROR"))
            } else {
                onResult(
                    FillOtpResult(
                        ok = obj.optBoolean("ok", false),
                        actualText = obj.optString("actual"),
                        strategyUsed = obj.optString("strategy"),
                    )
                )
            }
        }
    }

    /**
     * Smoothly scrolls the active CAPTCHA challenge container into the center of the viewport
     * across document and open Shadow DOM roots without altering or bypassing the challenge.
     */
    fun scrollToCaptcha(
        webView: WebView,
        onResult: (found: Boolean) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(false)
            return
        }
        val js = """
            (function() {
              function isVisible(el) {
                if (!el) return false;
                var s = window.getComputedStyle(el);
                if (!s || s.display === 'none' || s.visibility === 'hidden' || parseFloat(s.opacity || '1') <= 0.05) {
                  return false;
                }
                var r = el.getBoundingClientRect();
                return r.width > 10 && r.height > 10;
              }
              var roots = [document];
              function collectShadowRoots(root, depth) {
                if (depth > 3 || roots.length > 10) return;
                var all;
                try { all = root.querySelectorAll('*'); } catch (e) { return; }
                var limit = Math.min(all.length, 260);
                for (var i = 0; i < limit; i++) {
                  var sr = all[i].shadowRoot;
                  if (sr && roots.indexOf(sr) === -1) {
                    roots.push(sr);
                    collectShadowRoots(sr, depth + 1);
                  }
                }
              }
              collectShadowRoots(document, 0);

              function queryAllAcrossRoots(sel) {
                var out = [];
                for (var r = 0; r < roots.length; r++) {
                  try {
                    var found = roots[r].querySelectorAll(sel);
                    for (var i = 0; i < found.length; i++) out.push(found[i]);
                  } catch (e) {}
                }
                return out;
              }

              var target = null;
              var bestArea = 0;
              function pickCandidate(el, weight) {
                var r = el.getBoundingClientRect();
                var area = r.width * r.height * (weight || 1);
                if (area > bestArea) {
                  bestArea = area;
                  target = el;
                }
              }

              // Prefer largest active popup/challenge frame (e.g. reCAPTCHA bframe or hCaptcha modal over small anchor)
              var iframes = queryAllAcrossRoots('iframe');
              for (var k = 0; k < iframes.length; k++) {
                var f = iframes[k];
                if (!isVisible(f)) continue;
                var sig = ((f.src || '') + ' ' + (f.title || '') + ' ' + (f.id || '') + ' ' + (f.className || '')).toLowerCase();
                if (sig.indexOf('captcha') !== -1 || sig.indexOf('turnstile') !== -1 ||
                    sig.indexOf('recaptcha') !== -1 || sig.indexOf('hcaptcha') !== -1 ||
                    sig.indexOf('geetest') !== -1 || sig.indexOf('alicdn') !== -1 ||
                    sig.indexOf('yidun') !== -1 || sig.indexOf('verify') !== -1 ||
                    sig.indexOf('arkose') !== -1 || sig.indexOf('funcaptcha') !== -1 ||
                    sig.indexOf('captcha-delivery') !== -1 || sig.indexOf('datadome') !== -1 ||
                    sig.indexOf('tcaptcha') !== -1 || sig.indexOf('secsdk') !== -1) {
                  var w = (sig.indexOf('bframe') !== -1 || sig.indexOf('challenge') !== -1) ? 2.0 : 1.0;
                  pickCandidate(f, w);
                }
              }

              var vendorSelectors = [
                '.geetest_panel', '.geetest_box_wrap', '.geetest_window', '.geetest_widget',
                '.nc_wrapper', '#nc_1_wrapper', '.aliyun-captcha', '#aliyunCaptcha-window-popup',
                '.tcaptcha-transform', '#tcaptcha_transform', '.yidun_popup', '.yidun_modal',
                '.secsdk-captcha-drag-wrapper', '.captcha_verify_container', '#arkose-enforcement',
                '.cf-turnstile', '.h-captcha', '.g-recaptcha', '.verifybox', '.verify-mask',
                '[class*="captcha-modal"]', '[class*="captcha-dialog"]', '[class*="captcha-wrap"]',
                '[class*="verify-wrap"]', '[id*="aliyunCaptcha"]', '[id*="tcaptcha"]'
              ];
              for (var i = 0; i < vendorSelectors.length; i++) {
                var nodes = queryAllAcrossRoots(vendorSelectors[i]);
                for (var j = 0; j < nodes.length; j++) {
                  if (isVisible(nodes[j])) {
                    pickCandidate(nodes[j], 1.1);
                  }
                }
              }

              if (!target) {
                var overlays = queryAllAcrossRoots('div, section, aside');
                var limit = Math.min(overlays.length, 280);
                for (var m = 0; m < limit; m++) {
                  var el = overlays[m];
                  if (!isVisible(el)) continue;
                  var cs = window.getComputedStyle(el);
                  var z = parseInt(cs.zIndex || '0', 10);
                  if ((cs.position === 'fixed' || cs.position === 'absolute') && !isNaN(z) && z >= 999) {
                    var rect = el.getBoundingClientRect();
                    if (rect.width >= 160 && rect.height >= 80 &&
                        (el.querySelector('canvas') || el.querySelector('[role="slider"], [class*="slider"], [class*="drag"], input[type="text"]'))) {
                      pickCandidate(el, 1.0);
                    }
                  }
                }
              }

              if (!target) return 'NOT_FOUND';
              try {
                target.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
              } catch (e) {
                target.scrollIntoView(true);
              }
              return 'SCROLLED';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            onResult(raw?.trim('"') == "SCROLLED")
        }
    }

    /**
     * Clicks the visible built-in refresh button inside an open CAPTCHA widget (e.g. GeeTest,
     * Aliyun, Tencent, Yidun, ByteDance) so the user can load a fresh puzzle without restarting
     * the whole send-code flow. Strictly triggers only standard widget refresh UI.
     */
    fun clickCaptchaRefresh(
        webView: WebView,
        onResult: (clicked: Boolean) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(false)
            return
        }
        val js = """
            (function() {
              function isVisible(el) {
                if (!el) return false;
                var s = window.getComputedStyle(el);
                if (!s || s.display === 'none' || s.visibility === 'hidden' || parseFloat(s.opacity || '1') <= 0.05) {
                  return false;
                }
                var r = el.getBoundingClientRect();
                return r.width > 8 && r.height > 8;
              }
              var roots = [document];
              function collectShadowRoots(root, depth) {
                if (depth > 3 || roots.length > 10) return;
                var all;
                try { all = root.querySelectorAll('*'); } catch (e) { return; }
                var limit = Math.min(all.length, 260);
                for (var i = 0; i < limit; i++) {
                  var sr = all[i].shadowRoot;
                  if (sr && roots.indexOf(sr) === -1) {
                    roots.push(sr);
                    collectShadowRoots(sr, depth + 1);
                  }
                }
              }
              collectShadowRoots(document, 0);

              var selectors = [
                '.geetest_refresh_1', '.geetest_refresh', '.geetest_reload',
                '.aliyunCaptcha-btn-refresh', '.nc-lang-cnt a', '#aliyunCaptcha-btn-refresh',
                '.tc-refresh', '#tcaptcha_refresh', '.yidun_refresh',
                '.secsdk_captcha_refresh', '[class*="captcha-refresh"]', '[class*="verify-refresh"]',
                'button[aria-label*="refresh" i]', 'button[aria-label*="reload" i]',
                'a[title*="refresh" i]', 'div[title*="làm mới" i]'
              ];
              for (var r = 0; r < roots.length; r++) {
                for (var i = 0; i < selectors.length; i++) {
                  var nodes;
                  try { nodes = roots[r].querySelectorAll(selectors[i]); } catch (e) { continue; }
                  for (var j = 0; j < nodes.length; j++) {
                    if (isVisible(nodes[j])) {
                      nodes[j].click();
                      return 'CLICKED';
                    }
                  }
                }
              }
              return 'NOT_FOUND';
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            onResult(raw?.trim('"') == "CLICKED")
        }
    }

    /**
     * Visually isolates ONLY the active CAPTCHA widget/challenge onto a clean spotlight canvas
     * inside the same live WebView so DOM state, cookies, iframe sessions, and drag events
     * remain 100% intact. When enabled=false, restores the original webpage layout completely.
     */
    fun isolateCaptchaOnly(
        webView: WebView,
        enabled: Boolean,
        force: Boolean = false,
        onResult: (CaptchaIsolationResult) -> Unit,
    ) {
        if (!DomainLockPolicy.isVmosOrigin(webView.url)) {
            onResult(CaptchaIsolationResult(isolated = false))
            return
        }
        val forceFlag = if (force) "true" else "false"
        val js = if (!enabled) {
            """
            (function() {
              try {
                window.__vmosCapTarget = null;
                window.__vmosCapIsPopup = false;
                if (document.documentElement) {
                  document.documentElement.removeAttribute('data-vmos-spotlight');
                }
                var styles = document.querySelectorAll('style[data-vmos-cap-style="1"]');
                for (var i = 0; i < styles.length; i++) styles[i].remove();
                var marked = document.querySelectorAll('[data-vmos-cap-target], [data-vmos-cap-anc], [data-vmos-cap-popup], [data-vmos-cap-shadow-host]');
                for (var j = 0; j < marked.length; j++) {
                  marked[j].removeAttribute('data-vmos-cap-target');
                  marked[j].removeAttribute('data-vmos-cap-anc');
                  marked[j].removeAttribute('data-vmos-cap-popup');
                  marked[j].removeAttribute('data-vmos-cap-shadow-host');
                }
                var all = document.querySelectorAll('*');
                var limit = Math.min(all.length, 260);
                for (var k = 0; k < limit; k++) {
                  var sr = all[k].shadowRoot;
                  if (sr) {
                    var sStyles = sr.querySelectorAll('style[data-vmos-cap-style="1"]');
                    for (var s = 0; s < sStyles.length; s++) sStyles[s].remove();
                    var sMarked = sr.querySelectorAll('[data-vmos-cap-target], [data-vmos-cap-anc], [data-vmos-cap-popup]');
                    for (var m = 0; m < sMarked.length; m++) {
                      sMarked[m].removeAttribute('data-vmos-cap-target');
                      sMarked[m].removeAttribute('data-vmos-cap-anc');
                      sMarked[m].removeAttribute('data-vmos-cap-popup');
                    }
                  }
                }
                return JSON.stringify({ isolated: false, cleared: true, provider: '', kind: 'NONE' });
              } catch (e) {
                return JSON.stringify({ isolated: false, cleared: false, provider: '', kind: 'NONE' });
              }
            })();
            """.trimIndent()
        } else {
            """
            (function() {
              try {
                var forceReapply = $forceFlag;
                var spotlightOn = document.documentElement && document.documentElement.getAttribute('data-vmos-spotlight') === '1';
                function isVisible(el) {
                  if (!el) return false;
                  var s = window.getComputedStyle(el);
                  if (!s || s.display === 'none' || parseFloat(s.opacity || '1') <= 0.05) {
                    return false;
                  }
                  if (s.visibility === 'hidden') {
                    if (!spotlightOn) return false;
                    if (el.style && el.style.visibility === 'hidden') return false;
                  }
                  var r = el.getBoundingClientRect();
                  return r.width > 12 && r.height > 12;
                }

                // Collect document + open shadow roots
                var roots = [document];
                var rootHostMap = new Map();
                function collectShadowRoots(root, depth) {
                  if (depth > 3 || roots.length > 10) return;
                  var all;
                  try { all = root.querySelectorAll('*'); } catch (e) { return; }
                  var limit = Math.min(all.length, 280);
                  for (var i = 0; i < limit; i++) {
                    var sr = all[i].shadowRoot;
                    if (sr && roots.indexOf(sr) === -1) {
                      roots.push(sr);
                      rootHostMap.set(sr, all[i]);
                      collectShadowRoots(sr, depth + 1);
                    }
                  }
                }
                collectShadowRoots(document, 0);

                function queryAllAcrossRoots(sel) {
                  var out = [];
                  for (var r = 0; r < roots.length; r++) {
                    try {
                      var found = roots[r].querySelectorAll(sel);
                      for (var i = 0; i < found.length; i++) out.push({ el: found[i], root: roots[r] });
                    } catch (e) {}
                  }
                  return out;
                }

                function hoistToDocumentHost(entry) {
                  if (entry.root === document) return entry.el;
                  var curRoot = entry.root;
                  var curEl = entry.el;
                  var guard = 0;
                  while (curRoot && curRoot !== document && guard < 6) {
                    var host = rootHostMap.get(curRoot);
                    if (!host) break;
                    curEl = host;
                    curRoot = curEl.getRootNode ? curEl.getRootNode() : document;
                    guard++;
                  }
                  return curEl;
                }

                // Expand tight inner iframe/canvas/slider up to the complete widget card (keeping slider tracks + buttons intact)
                function hoistToCompleteWidget(el) {
                  var vw = window.innerWidth || document.documentElement.clientWidth || 390;
                  var vh = window.innerHeight || document.documentElement.clientHeight || 800;
                  var cur = el;
                  var p = cur.parentElement;
                  var steps = 0;
                  var kw = /captcha|verify|geetest|aliyun|nc_|tcaptcha|yidun|secsdk|arkose|recaptcha|hcaptcha|turnstile|dialog|modal|popup/i;
                  while (p && p !== document.body && p !== document.documentElement && steps < 3) {
                    var pr = p.getBoundingClientRect();
                    if (pr.width <= 0 || pr.height <= 0) break;
                    if (pr.width >= vw * 0.99 && pr.height >= vh * 0.95) break;
                    var sig = ((p.id || '') + ' ' + (p.className || '')).toString();
                    var looksTight = pr.width <= vw * 0.96 && pr.height <= vh * 0.88;
                    if (looksTight && kw.test(sig)) {
                      cur = p;
                      p = cur.parentElement;
                      steps++;
                    } else {
                      break;
                    }
                  }
                  return cur;
                }

                var best = null;
                var bestScore = 0;
                var bestProvider = '';
                var bestKind = 'UNKNOWN';

                function consider(entry, score, provider, kind) {
                  var el = entry.el;
                  if (!isVisible(el)) return;
                  var r = el.getBoundingClientRect();
                  if (r.width < 90 || r.height < 36) return;
                  var vw = window.innerWidth || document.documentElement.clientWidth || 390;
                  var vh = window.innerHeight || document.documentElement.clientHeight || 800;
                  if (r.width >= vw * 0.99 && r.height >= vh * 0.95 && !el.querySelector('canvas, iframe, [role="slider"]')) {
                    return;
                  }
                  var areaBoost = Math.min(r.width * r.height / 10000, 12);
                  var total = score + areaBoost;
                  if (total > bestScore) {
                    bestScore = total;
                    best = entry;
                    if (provider) bestProvider = provider;
                    if (kind) bestKind = kind;
                  }
                }

                // 1) Active challenge iframes (bframe/challenge popups outrank checkbox anchors)
                var iframes = queryAllAcrossRoots('iframe');
                for (var k = 0; k < iframes.length; k++) {
                  var f = iframes[k].el;
                  var sig = ((f.src || '') + ' ' + (f.title || '') + ' ' + (f.id || '') + ' ' + (f.className || '')).toLowerCase();
                  if (sig.indexOf('captcha') !== -1 || sig.indexOf('turnstile') !== -1 ||
                      sig.indexOf('recaptcha') !== -1 || sig.indexOf('hcaptcha') !== -1 ||
                      sig.indexOf('geetest') !== -1 || sig.indexOf('alicdn') !== -1 ||
                      sig.indexOf('yidun') !== -1 || sig.indexOf('verify') !== -1 ||
                      sig.indexOf('arkose') !== -1 || sig.indexOf('funcaptcha') !== -1 ||
                      sig.indexOf('captcha-delivery') !== -1 || sig.indexOf('datadome') !== -1 ||
                      sig.indexOf('tcaptcha') !== -1 || sig.indexOf('secsdk') !== -1) {
                    var fr = f.getBoundingClientRect();
                    var isPopupFrame = sig.indexOf('bframe') !== -1 || sig.indexOf('challenge') !== -1 || fr.height >= 240;
                    var pr = '';
                    var kd = isPopupFrame ? 'IMAGE_GRID' : 'CHECKBOX';
                    if (sig.indexOf('recaptcha') !== -1) pr = 'reCAPTCHA';
                    else if (sig.indexOf('hcaptcha') !== -1) pr = 'hCaptcha';
                    else if (sig.indexOf('turnstile') !== -1) { pr = 'Turnstile'; kd = 'CHECKBOX'; }
                    else if (sig.indexOf('geetest') !== -1) { pr = 'GeeTest'; kd = isPopupFrame ? 'IMAGE_GRID' : 'SLIDER'; }
                    else if (sig.indexOf('alicdn') !== -1) { pr = 'Aliyun'; kd = 'SLIDER'; }
                    else if (sig.indexOf('tcaptcha') !== -1) { pr = 'Tencent'; kd = 'SLIDER'; }
                    else if (sig.indexOf('yidun') !== -1) { pr = 'Yidun'; kd = 'SLIDER'; }
                    else if (sig.indexOf('secsdk') !== -1) { pr = 'ByteDance'; kd = 'SLIDER'; }
                    else if (sig.indexOf('arkose') !== -1 || sig.indexOf('funcaptcha') !== -1) { pr = 'Arkose'; kd = 'ROTATE'; }
                    else if (sig.indexOf('datadome') !== -1) { pr = 'DataDome'; kd = 'SLIDER'; }
                    var wrap = f;
                    var p = f.parentElement;
                    if (p && p !== document.body && p !== document.documentElement) {
                      var prRect = p.getBoundingClientRect();
                      if (prRect.width <= fr.width + 80 && prRect.height <= fr.height + 120 && prRect.width >= fr.width - 4) {
                        wrap = p;
                      }
                    }
                    consider({ el: wrap, root: iframes[k].root }, isPopupFrame ? 115 : 88, pr, kd);
                  }
                }

                // 2) Well-known vendor widget containers
                var rules = [
                  { sel: '.geetest_box_wrap, .geetest_panel_box, .geetest_window, .geetest_widget', pr: 'GeeTest', kd: 'SLIDER', sc: 110 },
                  { sel: '#aliyunCaptcha-window-popup, .aliyun-captcha, #nc_1_wrapper, .nc_wrapper', pr: 'Aliyun', kd: 'SLIDER', sc: 110 },
                  { sel: '.tcaptcha-transform, #tcaptcha_transform, .tc-drag', pr: 'Tencent', kd: 'SLIDER', sc: 110 },
                  { sel: '.yidun_modal__wrap, .yidun_popup, .yidun_panel', pr: 'Yidun', kd: 'SLIDER', sc: 108 },
                  { sel: '.secsdk-captcha-drag-wrapper, .captcha_verify_container, #captcha_container', pr: 'ByteDance', kd: 'SLIDER', sc: 108 },
                  { sel: '#arkose-enforcement', pr: 'Arkose', kd: 'ROTATE', sc: 105 },
                  { sel: '.cf-turnstile, .h-captcha, .g-recaptcha', pr: '', kd: 'CHECKBOX', sc: 82 },
                  { sel: '.verifybox, [class*="captcha-dialog"], [class*="captcha-modal"], [class*="captcha-content"], [class*="verify-wrap"]', pr: '', kd: 'UNKNOWN', sc: 95 }
                ];
                for (var rIdx = 0; rIdx < rules.length; rIdx++) {
                  var rl = rules[rIdx];
                  var nodes = queryAllAcrossRoots(rl.sel);
                  for (var nIdx = 0; nIdx < nodes.length; nIdx++) {
                    consider(nodes[nIdx], rl.sc, rl.pr, rl.kd);
                  }
                }

                // 3) High-z generic overlay containing canvas + slider/text input
                if (!best) {
                  var divs = queryAllAcrossRoots('div, section, aside');
                  var limit = Math.min(divs.length, 320);
                  for (var d = 0; d < limit; d++) {
                    var el = divs[d].el;
                    if (!isVisible(el)) continue;
                    var cs = window.getComputedStyle(el);
                    var z = parseInt(cs.zIndex || '0', 10);
                    if ((cs.position === 'fixed' || cs.position === 'absolute') && !isNaN(z) && z >= 999) {
                      var hasCanvas = !!el.querySelector('canvas');
                      var hasSlider = !!el.querySelector('[role="slider"], [class*="slider"], [class*="drag"], [class*="btn_slide"]');
                      var hasInput = !!el.querySelector('input[type="text"], input[type="number"]');
                      if (hasCanvas || hasSlider || hasInput) {
                        var rect = el.getBoundingClientRect();
                        if (rect.width >= 160 && rect.height >= 80 && rect.width <= (window.innerWidth || 400) * 0.98) {
                          consider(divs[d], (hasCanvas && hasSlider) ? 102 : 90, '', hasCanvas && hasSlider ? 'SLIDER' : (hasInput ? 'TEXT_INPUT' : 'UNKNOWN'));
                        }
                      }
                    }
                  }
                }

                if (!best) {
                  // Clear any stale spotlight if the widget disappeared so user sees the real page cleanly
                  window.__vmosCapTarget = null;
                  window.__vmosCapIsPopup = false;
                  if (document.documentElement) {
                    document.documentElement.removeAttribute('data-vmos-spotlight');
                  }
                  var rmStyles = document.querySelectorAll('style[data-vmos-cap-style="1"]');
                  for (var rs = 0; rs < rmStyles.length; rs++) rmStyles[rs].remove();
                  var rmMarked = document.querySelectorAll('[data-vmos-cap-target], [data-vmos-cap-anc], [data-vmos-cap-popup], [data-vmos-cap-shadow-host]');
                  for (var rm = 0; rm < rmMarked.length; rm++) {
                    rmMarked[rm].removeAttribute('data-vmos-cap-target');
                    rmMarked[rm].removeAttribute('data-vmos-cap-anc');
                    rmMarked[rm].removeAttribute('data-vmos-cap-popup');
                    rmMarked[rm].removeAttribute('data-vmos-cap-shadow-host');
                  }
                  return JSON.stringify({ isolated: false, cleared: true, provider: '', kind: 'NONE' });
                }

                var rawTarget = hoistToDocumentHost(best);
                var target = (best.root === document) ? hoistToCompleteWidget(rawTarget) : rawTarget;
                var tStyle = window.getComputedStyle(target);
                var tRectBefore = target.getBoundingClientRect();
                var vhNow = window.innerHeight || document.documentElement.clientHeight || 800;
                var isPopup = (tStyle.position === 'fixed' || tStyle.position === 'absolute') && tRectBefore.height < vhNow * 0.85;
                var existingStyle = document.querySelector('style[data-vmos-cap-style="1"]');

                // Idempotent fast-path: DO NOT strip/re-inject CSS if the exact same live widget is already isolated.
                // This prevents constant flicker and dropped slider drags.
                if (!forceReapply &&
                    existingStyle &&
                    window.__vmosCapTarget === target &&
                    window.__vmosCapIsPopup === isPopup &&
                    target.getAttribute('data-vmos-cap-target') === '1') {
                  return JSON.stringify({
                    isolated: true,
                    unchanged: true,
                    cleared: false,
                    isPopup: isPopup,
                    provider: bestProvider,
                    kind: bestKind,
                    width: Math.round(tRectBefore.width),
                    height: Math.round(tRectBefore.height)
                  });
                }

                // Clean previous marks before applying new target
                var oldMarked = document.querySelectorAll('[data-vmos-cap-target], [data-vmos-cap-anc], [data-vmos-cap-popup], [data-vmos-cap-shadow-host]');
                for (var o = 0; o < oldMarked.length; o++) {
                  oldMarked[o].removeAttribute('data-vmos-cap-target');
                  oldMarked[o].removeAttribute('data-vmos-cap-anc');
                  oldMarked[o].removeAttribute('data-vmos-cap-popup');
                  oldMarked[o].removeAttribute('data-vmos-cap-shadow-host');
                }
                if (existingStyle) existingStyle.remove();

                target.setAttribute('data-vmos-cap-target', '1');
                if (isPopup) {
                  target.setAttribute('data-vmos-cap-popup', '1');
                }

                var anc = target.parentElement;
                while (anc && anc !== document.documentElement) {
                  anc.setAttribute('data-vmos-cap-anc', '1');
                  anc = anc.parentElement;
                }

                if (document.documentElement) {
                  document.documentElement.setAttribute('data-vmos-spotlight', '1');
                }

                var styleEl = document.createElement('style');
                styleEl.setAttribute('data-vmos-cap-style', '1');
                styleEl.textContent =
                  'html, body { background: #0E1319 !important; overflow: auto !important; }' +
                  'body * { visibility: hidden !important; pointer-events: none !important; }' +
                  '[data-vmos-cap-anc="1"] { overflow: visible !important; filter: none !important; clip-path: none !important; }' +
                  '[data-vmos-cap-target="1"], [data-vmos-cap-target="1"] * { visibility: visible !important; pointer-events: auto !important; }' +
                  '[data-vmos-cap-target="1"] { z-index: 2147483640 !important; border-radius: 14px !important; box-shadow: 0 20px 56px rgba(0,0,0,0.68), 0 0 0 2px rgba(79,195,247,0.65) !important; }' +
                  '[data-vmos-cap-popup="1"] { position: fixed !important; top: 50% !important; left: 50% !important; right: auto !important; bottom: auto !important; transform: translate(-50%, -50%) !important; margin: 0 !important; max-width: 96vw !important; max-height: 90vh !important; overflow: auto !important; }';
                (document.head || document.documentElement).appendChild(styleEl);

                window.__vmosCapTarget = target;
                window.__vmosCapIsPopup = isPopup;

                if (!isPopup) {
                  try {
                    target.scrollIntoView({ behavior: 'instant', block: 'center', inline: 'center' });
                  } catch (e) {
                    target.scrollIntoView(true);
                  }
                }

                var tr = target.getBoundingClientRect();
                return JSON.stringify({
                  isolated: true,
                  unchanged: false,
                  cleared: false,
                  isPopup: isPopup,
                  provider: bestProvider,
                  kind: bestKind,
                  width: Math.round(tr.width),
                  height: Math.round(tr.height)
                });
              } catch (e) {
                return JSON.stringify({ isolated: false, cleared: false, provider: '', kind: 'NONE' });
              }
            })();
            """.trimIndent()
        }

        webView.evaluateJavascript(js) { raw ->
            val obj = decodeJsJsonString(raw)
            if (obj == null) {
                onResult(CaptchaIsolationResult(isolated = false))
            } else {
                val parsedKind = runCatching { CaptchaKind.valueOf(obj.optString("kind", "NONE")) }
                    .getOrDefault(CaptchaKind.NONE)
                onResult(
                    CaptchaIsolationResult(
                        isolated = obj.optBoolean("isolated", false),
                        provider = obj.optString("provider"),
                        kind = parsedKind,
                        widthPx = obj.optInt("width", 0),
                        heightPx = obj.optInt("height", 0),
                    )
                )
            }
        }
    }

    data class CaptchaIsolationResult(
        val isolated: Boolean,
        val provider: String = "",
        val kind: CaptchaKind = CaptchaKind.NONE,
        val widthPx: Int = 0,
        val heightPx: Int = 0,
    )

    private fun parseSnapshotJson(raw: String?): AuthDomSnapshot {
        val obj = decodeJsJsonString(raw) ?: return AuthDomSnapshot(isVmosOrigin = true)
        val seconds = if (obj.isNull("countdownSeconds")) {
            null
        } else {
            obj.optInt("countdownSeconds").takeIf { it in 1..60 }
        }
        val kindRaw = obj.optString("captchaKind", "NONE")
        val parsedKind = runCatching { CaptchaKind.valueOf(kindRaw) }.getOrDefault(CaptchaKind.NONE)
        return AuthDomSnapshot(
            isVmosOrigin = true,
            hasEmailInput = obj.optBoolean("hasEmailInput", false),
            emailValue = obj.optString("emailValue"),
            hasPrimaryBtn = obj.optBoolean("hasPrimaryBtn", false),
            primaryBtnDisabled = obj.optBoolean("primaryBtnDisabled", false),
            hasSendCodeLink = obj.optBoolean("hasSendCodeLink", false),
            sendCodeDisabled = obj.optBoolean("sendCodeDisabled", false),
            countdownSeconds = seconds,
            countdownSentDetected = obj.optBoolean("countdownSentDetected", false),
            captchaVisible = obj.optBoolean("captchaVisible", false),
            vendorCaptchaMatched = obj.optBoolean("vendorCaptchaMatched", false),
            captchaIframeMatched = obj.optBoolean("captchaIframeMatched", false),
            sliderCanvasMatched = obj.optBoolean("sliderCanvasMatched", false),
            highZOverlayCount = obj.optInt("highZOverlayCount", 0),
            captchaKeywordMatched = obj.optBoolean("captchaKeywordMatched", false),
            captchaExpiredText = obj.optString("captchaExpiredText"),
            loadingSpinnerVisible = obj.optBoolean("loadingSpinnerVisible", false),
            shadowRootsScanned = obj.optInt("shadowRootsScanned", 0),
            captchaKind = parsedKind,
            captchaProvider = obj.optString("captchaProvider"),
            visibleErrorText = obj.optString("visibleErrorText"),
            visibleErrorKey = obj.optString("visibleErrorKey"),
            hasCodeCells = obj.optBoolean("hasCodeCells", false),
            codeCellsCount = obj.optInt("codeCellsCount", 0),
            codeCellsText = obj.optString("codeCellsText"),
        )
    }

    private fun decodeJsJsonString(raw: String?): JSONObject? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            val unwrapped = if (raw.startsWith("\"")) {
                org.json.JSONTokener(raw).nextValue().toString()
            } else {
                raw
            }
            JSONObject(unwrapped)
        }.getOrNull()
    }
}
