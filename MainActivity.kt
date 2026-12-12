package com.carteira.ussd

import android.Manifest
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    // Preencha com os comandos reais de saldo do seu chip
    private val comandoSaldoMpesa = "*XXX#"
    private val comandoSaldoEmola = "*YYY#"

    private lateinit var campoComando: EditText
    private lateinit var textoStatus: TextView
    private lateinit var textoResposta: TextView

    private var passosPendentes: List<String> = emptyList()
    private val historico = StringBuilder()

    private val pedirPermissao = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { concedida ->
        if (concedida) {
            confirmar(passosPendentes)
        } else {
            textoStatus.text = "Permissão de chamada é necessária para executar USSD."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        campoComando = findViewById(R.id.campoComando)
        textoStatus = findViewById(R.id.textoStatus)
        textoResposta = findViewById(R.id.textoResposta)

        findViewById<TextView>(R.id.botaoSaldoMpesa).setOnClickListener { iniciar(comandoSaldoMpesa) }
        findViewById<TextView>(R.id.botaoSaldoEmola).setOnClickListener { iniciar(comandoSaldoEmola) }
        findViewById<TextView>(R.id.botaoExecutar).setOnClickListener {
            iniciar(campoComando.text.toString())
        }
    }

    private fun iniciar(comando: String) {
        val passos = montarPassos(comando)
        if (passos == null) {
            textoStatus.text = "Formato inválido. Exemplo: *162#*7*2*1024"
            return
        }
        passosPendentes = passos
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            pedirPermissao.launch(Manifest.permission.CALL_PHONE)
        } else {
            confirmar(passos)
        }
    }

    // Separa o comando digitado em passos que vão um de cada vez.
    // Exemplo: "*162#*7*2*1024" vira ["*162#", "7", "2", "1024"]
    private fun montarPassos(texto: String): List<String>? {
        val t = texto.trim()
        if (!Regex("""^\*[0-9*#]+$""").matches(t)) return null

        val fim = t.indexOf('#')
        if (fim == -1) return listOf(t)

        val primeiro = t.substring(0, fim + 1)
        val resto = t.substring(fim + 1).trim('*')

        val passos = mutableListOf(primeiro)
        resto.split('*').filter { it.isNotEmpty() }.forEach { passos.add(it) }
        return passos
    }

    private fun confirmar(passos: List<String>) {
        val lista = passos.joinToString("\n") { "→ $it" }
        AlertDialog.Builder(this)
            .setTitle("Executar comando?")
            .setMessage("Vou enviar estes passos, um de cada vez:\n\n$lista\n\nConfirma?")
            .setPositiveButton("Executar") { _, _ ->
                historico.clear()
                enviarPasso(passos, 0)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // Envia um passo. Quando a operadora responde, envia o próximo.
    private fun enviarPasso(passos: List<String>, indice: Int) {
        val telefonia = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        textoStatus.text = "Enviando passo ${indice + 1} de ${passos.size}: ${passos[indice]}..."

        try {
            telefonia.sendUssdRequest(
                passos[indice],
                object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(
                        tm: TelephonyManager,
                        request: String,
                        response: CharSequence
                    ) {
                        historico.append("[${passos[indice]}]\n$response\n\n")
                        textoResposta.text = historico.toString()

                        if (indice + 1 < passos.size) {
                            enviarPasso(passos, indice + 1)
                        } else {
                            textoStatus.text = "Concluído."
                            registrarLog(passos, "ok")
                        }
                    }

                    override fun onReceiveUssdResponseFailed(
                        tm: TelephonyManager,
                        request: String,
                        failureCode: Int
                    ) {
                        textoStatus.text = "Falhou no passo ${indice + 1} (código $failureCode)."
                        registrarLog(passos, "falha no passo ${indice + 1}, código $failureCode")
                    }
                },
                Handler(Looper.getMainLooper())
            )
        } catch (e: SecurityException) {
            textoStatus.text = "Sem permissão para executar USSD neste celular."
        }
    }

    // Guarda só data, comando e resultado. A resposta da operadora não é gravada,
    // porque pode conter saldo e dados pessoais.
    private fun registrarLog(passos: List<String>, resultado: String) {
        val data = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date())
        File(filesDir, "ussd_log.txt").appendText("$data | ${passos.joinToString(" ")} | $resultado\n")
    }
}
