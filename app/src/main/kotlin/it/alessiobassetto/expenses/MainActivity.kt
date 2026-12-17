package it.alessiobassetto.expenses

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.alessiobassetto.expenses.engine.model.Pot
import it.alessiobassetto.expenses.engine.money.ItalianFormat
import it.alessiobassetto.expenses.engine.money.Money
import it.alessiobassetto.expenses.ui.theme.ExpensesTheme

/**
 * Schermata provvisoria della Fase 1: verifica sul telefono che il database
 * si crei con le 8 categorie e che i saldi si leggano. La vera interfaccia arriva in Fase 3.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ExpensesApp).container
        setContent {
            ExpensesTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    DatabaseStatus(container)
                }
            }
        }
    }
}

@Composable
private fun DatabaseStatus(container: AppContainer) {
    val categories by container.categories.observeActive().collectAsStateWithLifecycle(emptyList())
    val available by container.ledger.observeBalance(Pot.AVAILABLE).collectAsStateWithLifecycle(Money.ZERO)
    val savings by container.ledger.observeBalance(Pot.SAVINGS).collectAsStateWithLifecycle(Money.ZERO)

    Column(
        modifier = Modifier.safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Expenses", style = MaterialTheme.typography.headlineMedium)
        Text("Database locale pronto (Fase 1)", style = MaterialTheme.typography.bodyMedium)
        Text("Disponibile: ${ItalianFormat.money(available)}")
        Text("Fondo Risparmio: ${ItalianFormat.money(savings)}")
        Text("Categorie (${categories.size}):", style = MaterialTheme.typography.titleMedium)
        categories.forEach { Text("• ${it.name}") }
    }
}
