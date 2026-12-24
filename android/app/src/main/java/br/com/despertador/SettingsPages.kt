package br.com.despertador

import android.view.View

/** Aba Ajustes. */
class SettingsPage(private val nav: Nav, private val store: Store, private val issues: Issues) {
    private val ctx = nav.activity

    fun build(): View = with(ctx) {
        page("Ajustes") {
            val pending = issues.all()
            if (pending.isEmpty()) addSpaced(notice("Tudo certo com as permissões", okColor), 8)
            else {
                addSection("Pendências")
                addSpaced(card {
                    for (issue in pending) {
                        addView(row(issue.text, value = "Corrigir", color = if (issue.blocksRinging) danger else warn) { issue.fix() })
                    }
                }, 8)
            }
            addSection("Despertador")
            addSpaced(card {
                addView(row("Computador", "Pareamento e conexão", if (store.isPaired) "Pareado" else "Não pareado") { nav.open(Place.COMPUTER) })
                addView(row("Testar o alarme", "Toca de verdade em ${Config.TEST_DELAY_S} s") { nav.open(Place.TEST) })
            }, 8)
            addSection("Verificação depois do alarme")
            addSpaced(card {
                addView(row("Atraso até a verificação", value = "${store.verifyDelayMin} min") {
                    pick("Minutos entre desligar o alarme e a verificação", (1..60).toList(), store.verifyDelayMin, "min") { store.verifyDelayMin = it }
                })
                addView(row("Prazo para repetir o ritual", "Depois disso o volume vai ao máximo", "${store.verifyWindowMin} min") {
                    pick("Prazo da verificação", (1..15).toList(), store.verifyWindowMin, "min") { store.verifyWindowMin = it }
                })
                addView(row("Volume da verificação", value = "${store.verifyVolumePct}%") {
                    pick("Volume da verificação", (5..100 step 5).toList(), store.verifyVolumePct, "%") { store.verifyVolumePct = it }
                })
            }, 8)
            addSection("Plano B")
            addSpaced(card {
                addView(row("Contas para desligar", "Seguidas, sem errar, quando o computador não responde", "${store.mathCount}") {
                    pick("Contas seguidas, sem errar", (3..20).toList(), store.mathCount, "") { store.mathCount = it }
                })
            }, 8)
            addSpaced(textButton("Restaurar padrões") {
                confirm("Voltar os ajustes da verificação e do plano B aos valores padrão?", "Restaurar") { store.resetSettings(); nav.refresh() }
            }, 12)
            val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"
            addSpaced(label("Despertador $version", 13f, muted), 8)
        }
    }

    private fun pick(title: String, values: List<Int>, current: Int, unit: String, onPick: (Int) -> Unit) =
        ctx.numberDialog(title, values, current, { "$it $unit".trim() }) { onPick(it); nav.refresh() }
}

/** Ajustes › Testar o alarme. */
class TestPage(private val nav: Nav, private val store: Store, private val issues: Issues, private val computer: ComputerPage) {
    private val ctx = nav.activity

    fun build(): View = with(ctx) {
        page("Testar o alarme", onBack = nav::back) {
            addSpaced(hint("Toca de verdade e avisa o computador, igual a um alarme agendado. " +
                "Depois de tocar no botão, bloqueie a tela para ver como será de manhã."), 0)
            val blocking = issues.all().filter { it.blocksRinging }
            if (blocking.isNotEmpty()) {
                addSpaced(notice("Resolva antes em Ajustes:\n" + blocking.joinToString("\n") { "• ${it.text}" }, danger) { nav.open(Place.SETTINGS) }, 12)
            }
            addSpaced(button("Testar alarme em ${Config.TEST_DELAY_S} s") { test(RingMode.ALARM) }, 20)
            addSpaced(hint("Depois de desligar, vem a verificação em ${store.verifyDelayMin} min."), 4)
            addSpaced(softButton("Testar verificação em ${Config.TEST_DELAY_S} s") { test(RingMode.VERIFY) }, 16)
            addSpaced(hint("Toca a ${store.verifyVolumePct}% e dá ${store.verifyWindowMin} min para repetir o ritual."), 4)
            addSection("Conexão")
            addSpaced(card {
                addView(row("Computador", computer.probeText, store.host ?: "Não pareado") { nav.open(Place.COMPUTER) })
            }, 8)
            if (store.isPaired) addSpaced(softButton("Verificar conexão") { computer.probe() }, 12)
        }
    }

    private fun test(mode: RingMode) {
        if (issues.all().any { it.blocksRinging }) {
            ctx.toast("Resolva as pendências (aba Ajustes) antes de testar.")
            return
        }
        val scheduled = Scheduler.schedule(ctx, System.currentTimeMillis() + Config.TEST_DELAY_S * 1000, Kind.TEST, mode)
        ctx.toast(if (scheduled) "Vai tocar em ${Config.TEST_DELAY_S} s. Bloqueie a tela para testar de verdade." else "Sem permissão para alarmes exatos.")
    }
}
