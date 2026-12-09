package com.eric.financas.pluggy;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/**
 * Sugere o NOME de uma categoria do app a partir da categoria da Pluggy (em inglês) e da descrição.
 * É um ponto de partida: o que não bater cai em "Outros"/"Outras receitas" e você ajusta na revisão.
 * Para afinar, é só mexer nas listas abaixo depois de ver os seus dados reais.
 */
public final class PluggyCategoryMapper {

    public static final String DEFAULT_EXPENSE = "Outros";
    public static final String DEFAULT_INCOME = "Outras receitas";

    private record Rule(String categoryName, List<String> keywords) {
    }

    private static final List<Rule> EXPENSE_RULES = List.of(
            new Rule("Alimentação", List.of("grocer", "supermarket", "food", "eating", "restaurant", "delivery",
                    "ifood", "padaria", "mercado", "lanche", "pizza", "bakery")),
            new Rule("Transporte", List.of("transport", "taxi", "ride", "uber", "fuel", "gas station", "parking",
                    "toll", "combustivel", "posto")),
            new Rule("Moradia", List.of("housing", "rent", "utilities", "electric", "water", "internet",
                    "condominio", "aluguel")),
            new Rule("Lazer", List.of("entertainment", "leisure", "streaming", "games", "cinema", "netflix",
                    "spotify", "travel", "lazer")));

    private static final List<Rule> INCOME_RULES = List.of(
            new Rule("Salário", List.of("salary", "payroll", "salario")));

    private PluggyCategoryMapper() {
    }

    public static String suggestedName(BankTransaction tx) {
        String haystack = normalize(tx.pluggyCategory() + " " + tx.description());
        for (Rule rule : tx.credit() ? INCOME_RULES : EXPENSE_RULES) {
            for (String kw : rule.keywords()) {
                if (haystack.contains(kw)) return rule.categoryName();
            }
        }
        return tx.credit() ? DEFAULT_INCOME : DEFAULT_EXPENSE;
    }

    static String normalize(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT);
    }
}
