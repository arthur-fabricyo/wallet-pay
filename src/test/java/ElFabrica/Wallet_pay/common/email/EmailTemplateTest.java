package ElFabrica.Wallet_pay.common.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class EmailTemplateTest {

    private static EmailTemplate.Rendered sample(String name) {
        return EmailTemplate.titled("Olá, " + name)
                .paragraph("Primeira linha\nsegunda linha")
                .button("Confirmar", "https://app.example/x?token=a&b=c")
                .code("Código", "tok_123")
                .items(List.of("item 1", "item <2>"))
                .footer("Rodapé")
                .render();
    }

    @Test
    void textPartHasEveryBlockInOrder() {
        String text = sample("Ana").text();

        assertThat(text).startsWith("Olá, Ana\n\n")
                .contains("Primeira linha\nsegunda linha\n\n")
                .contains("Confirmar: https://app.example/x?token=a&b=c\n\n")
                .contains("Código: tok_123\n\n")
                .contains("- item 1\n- item <2>\n")
                .endsWith("--\nRodapé\nEsta é uma mensagem automática do Wallet Pay. Não responda este e-mail.\n");
        assertThat(text.indexOf("Primeira")).isLessThan(text.indexOf("Confirmar"));
    }

    @Test
    void htmlPartEscapesEveryValue() {
        String html = sample("<script>alert('x')</script>").html();

        assertThat(html).doesNotContain("<script>")
                .contains("Olá, &lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;")
                .contains("href=\"https://app.example/x?token=a&amp;b=c\"")
                .contains("item &lt;2&gt;")
                .contains("Primeira linha<br>segunda linha")
                .contains("<html lang=\"pt-BR\">");
    }

    @Test
    void buildsAMultipartMessage() {
        EmailMessage message = EmailTemplate.titled("Título").paragraph("Corpo").to("ana@email.com", "Assunto");

        assertThat(message.body()).contains("Corpo");
        assertThat(message.html()).contains("<p").contains("Corpo");
    }
}
