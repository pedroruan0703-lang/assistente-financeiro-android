package com.assistentefinanceiro.app;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FieldValue;
import java.util.HashMap;
import java.util.Map;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

public class MainActivity extends Activity {
    private WebView webView;
    private FirebaseAuth firebaseAuth;
    private FirebaseFirestore firestore;
    private boolean pageReady = false;

    private void publishAuthState(String message) {
        if (webView == null || !pageReady) return;
        FirebaseUser user = firebaseAuth == null ? null : firebaseAuth.getCurrentUser();
        final boolean signedIn = user != null;
        final String name = user == null || user.getDisplayName() == null ? "" : user.getDisplayName();
        final String email = user == null || user.getEmail() == null ? "" : user.getEmail();
        final String safeMessage = message == null ? "" : message;
        runOnUiThread(() -> webView.evaluateJavascript(
            "window.onNativeAuthState && window.onNativeAuthState(" + signedIn + "," +
            org.json.JSONObject.quote(name) + "," + org.json.JSONObject.quote(email) + "," +
            org.json.JSONObject.quote(safeMessage) + ");", null));
    }

    private class AuthBridge {
        @JavascriptInterface public void signIn(String email, String password) {
            firebaseAuth.signInWithEmailAndPassword(email, password)
                .addOnSuccessListener(r -> publishAuthState("Login realizado com sucesso."))
                .addOnFailureListener(e -> publishAuthState("Não foi possível entrar: " + e.getLocalizedMessage()));
        }
        @JavascriptInterface public void signUp(String name, String email, String password) {
            if (name == null || name.trim().isEmpty()) { publishAuthState("Informe seu nome."); return; }
            firebaseAuth.createUserWithEmailAndPassword(email, password)
                .addOnSuccessListener(r -> {
                    FirebaseUser user = firebaseAuth.getCurrentUser();
                    if (user == null) return;
                    UserProfileChangeRequest profile = new UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build();
                    user.updateProfile(profile).addOnCompleteListener(t -> publishAuthState(t.isSuccessful() ? "Conta criada e perfil atualizado." : "Conta criada; não foi possível salvar o nome."));
                })
                .addOnFailureListener(e -> publishAuthState("Não foi possível criar a conta: " + e.getLocalizedMessage()));
        }
        @JavascriptInterface public void resetPassword(String email) {
            firebaseAuth.sendPasswordResetEmail(email)
                .addOnSuccessListener(r -> publishAuthState("Enviamos um link de recuperação para seu e-mail."))
                .addOnFailureListener(e -> publishAuthState("Não foi possível enviar o link: " + e.getLocalizedMessage()));
        }
        @JavascriptInterface public void updateName(String name) {
            FirebaseUser user = firebaseAuth.getCurrentUser();
            if (user == null) { publishAuthState("Entre na sua conta primeiro."); return; }
            if (name == null || name.trim().isEmpty()) { publishAuthState("Informe um nome válido."); return; }
            UserProfileChangeRequest profile = new UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build();
            user.updateProfile(profile).addOnSuccessListener(r -> publishAuthState("Nome atualizado."))
                .addOnFailureListener(e -> publishAuthState("Erro ao atualizar nome: " + e.getLocalizedMessage()));
        }
        @JavascriptInterface public void updatePassword(String password) {
            FirebaseUser user = firebaseAuth.getCurrentUser();
            if (user == null) { publishAuthState("Entre na sua conta primeiro."); return; }
            if (password == null || password.length() < 6) { publishAuthState("A nova senha precisa ter pelo menos 6 caracteres."); return; }
            user.updatePassword(password).addOnSuccessListener(r -> publishAuthState("Senha alterada com sucesso."))
                .addOnFailureListener(e -> publishAuthState("Por segurança, talvez seja necessário entrar novamente antes de alterar a senha: " + e.getLocalizedMessage()));
        }
        @JavascriptInterface public void signOut() { firebaseAuth.signOut(); publishAuthState("Você saiu da conta."); }
    }

    private void publishCloudResult(String callback, String payload, String message) {
        if (webView == null || !pageReady) return;
        runOnUiThread(() -> webView.evaluateJavascript(
            callback + "(" + org.json.JSONObject.quote(payload == null ? "" : payload) + "," +
            org.json.JSONObject.quote(message == null ? "" : message) + ");", null));
    }

    private class CloudBridge {
        @JavascriptInterface public void getBackup() {
            FirebaseUser user = firebaseAuth.getCurrentUser();
            if (user == null) { publishCloudResult("window.onCloudBackupLoaded", "", "Entre na sua conta para sincronizar."); return; }
            firestore.collection("users").document(user.getUid()).collection("backups").document("current").get()
                .addOnSuccessListener(doc -> {
                    String payload = doc.exists() ? doc.getString("payload") : "";
                    publishCloudResult("window.onCloudBackupLoaded", payload, doc.exists() ? "Backup encontrado." : "Ainda não existe backup na nuvem.");
                })
                .addOnFailureListener(e -> publishCloudResult("window.onCloudBackupLoaded", "", "Erro ao buscar backup: " + e.getLocalizedMessage()));
        }

        @JavascriptInterface public void saveBackup(String payload) {
            FirebaseUser user = firebaseAuth.getCurrentUser();
            if (user == null) { publishCloudResult("window.onCloudBackupSaved", "", "Entre na sua conta para salvar na nuvem."); return; }
            if (payload == null || payload.length() > 850000) { publishCloudResult("window.onCloudBackupSaved", "", "Backup muito grande ou inválido."); return; }
            Map<String,Object> data = new HashMap<>();
            data.put("payload", payload);
            data.put("updatedAt", FieldValue.serverTimestamp());
            firestore.collection("users").document(user.getUid()).collection("backups").document("current").set(data)
                .addOnSuccessListener(v -> publishCloudResult("window.onCloudBackupSaved", "", "Backup salvo na nuvem."))
                .addOnFailureListener(e -> publishCloudResult("window.onCloudBackupSaved", "", "Erro ao salvar backup: " + e.getLocalizedMessage()));
        }
    }

    private void applySystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(0);
    }

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applySystemBars();
        Window w = getWindow();
        w.setStatusBarColor(android.graphics.Color.rgb(11,16,13));
        w.setNavigationBarColor(android.graphics.Color.rgb(11,16,13));
        firebaseAuth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();
        webView = new WebView(this);
        webView.setBackgroundColor(android.graphics.Color.rgb(11,16,13));
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new AuthBridge(), "AndroidAuth");
        webView.addJavascriptInterface(new CloudBridge(), "AndroidCloud");
        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                pageReady = true;
                publishAuthState(firebaseAuth.getCurrentUser() == null ? "Você ainda não entrou em uma conta." : "Conta conectada.");
            }
        });
        setContentView(webView);
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
