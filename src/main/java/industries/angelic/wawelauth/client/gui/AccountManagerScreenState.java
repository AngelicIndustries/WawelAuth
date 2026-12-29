package industries.angelic.wawelauth.client.gui;

import java.io.File;

import industries.angelic.wawelauth.client.auth.ProviderEditor;
import industries.angelic.wawelauth.wawelclient.AccountActionQuery;
import industries.angelic.wawelauth.wawelclient.ServerCapabilities;
import industries.angelic.wawelauth.wawelclient.data.ClientAccount;
import industries.angelic.wawelauth.wawelclient.data.ClientProvider;
import industries.angelic.wawelauth.wawelcore.data.AccountActions;
import industries.angelic.wawelauth.wawelcore.data.TextureType;

final class AccountManagerScreenState {

    ClientProvider selectedProvider;
    ClientAccount selectedAccount;

    long localAuthFingerprintCopiedUntilMs;
    long profileUuidCopiedUntilMs;

    ServerCapabilities connectedServerCapabilities;

    long pendingRemoveAccountId = -1L;
    String pendingRemoveAccountName;
    boolean pendingRemoveAccountOffline;
    String pendingProviderSettingsName;
    String pendingProviderProxyName;
    ProviderEditor pendingProviderDelete;
    long pendingCredentialDeleteAccountId = -1L;
    String pendingCredentialDeleteAccountName;
    String pendingCredentialDeletePassword;
    String pendingCredentialDeleteCode;

    File selectedSkinFile;
    File selectedCapeFile;
    String textureUploadStatus = "";
    long textureFilePickerRequestId;
    boolean pendingTextureUploadSkin;
    File pendingTextureUploadFile;
    boolean pendingTextureUploadSlim;
    TextureType pendingTextureResetType;

    final AccountActionQuery actions = new AccountActionQuery();
    long nextStatusUiRefreshAtMs;

    AccountActions credentialActions() {
        if (selectedAccount == null || selectedProvider == null
            || !selectedProvider.getName()
                .equals(selectedAccount.getProviderName()))
            return AccountActions.UNSUPPORTED;
        return actions.current(selectedProvider);
    }

    void resetForBuild() {
        this.localAuthFingerprintCopiedUntilMs = 0L;
        this.profileUuidCopiedUntilMs = 0L;
        this.connectedServerCapabilities = null;
        this.pendingRemoveAccountId = -1L;
        this.pendingRemoveAccountName = null;
        this.pendingRemoveAccountOffline = false;
        this.pendingProviderSettingsName = null;
        this.pendingProviderProxyName = null;
        this.pendingProviderDelete = null;
        this.pendingCredentialDeleteAccountId = -1L;
        this.pendingCredentialDeleteAccountName = null;
        this.pendingCredentialDeletePassword = null;
        this.pendingCredentialDeleteCode = null;
        this.selectedSkinFile = null;
        this.selectedCapeFile = null;
        this.textureUploadStatus = "";
        this.textureFilePickerRequestId++;
        this.pendingTextureUploadSkin = true;
        this.pendingTextureUploadFile = null;
        this.pendingTextureUploadSlim = true;
        this.pendingTextureResetType = null;
        this.actions.invalidate();
        this.nextStatusUiRefreshAtMs = 0L;
    }
}
