package nacos

import (
	"testing"

	"github.com/chenzm77/group-buy-market/group-buy-market-gateway/internal/config"
	"github.com/nacos-group/nacos-sdk-go/v2/clients/config_client"
	"github.com/nacos-group/nacos-sdk-go/v2/vo"
)

type sdkStub struct {
	config_client.IConfigClient
	getParam    vo.ConfigParam
	listenParam vo.ConfigParam
	cancelParam vo.ConfigParam
	closed      bool
}

func (s *sdkStub) GetConfig(param vo.ConfigParam) (string, error) {
	s.getParam = param
	return "configuration text", nil
}

func (s *sdkStub) ListenConfig(param vo.ConfigParam) error {
	s.listenParam = param
	return nil
}

func (s *sdkStub) CancelListenConfig(param vo.ConfigParam) error {
	s.cancelParam = param
	return nil
}

func (s *sdkStub) CloseClient() { s.closed = true }

func TestSDKCoordinatesCallbacksAndClose(t *testing.T) {
	sdk := &sdkStub{}
	client := &ConfigClient{sdk: sdk, group: "GROUP_BUY_MARKET"}
	dataID := "group-buy-market-auth-gateway-api.json"
	content, err := client.Get(dataID)
	if err != nil || content != "configuration text" || sdk.getParam.DataId != dataID || sdk.getParam.Group != client.group {
		t.Fatal("Get did not pass the correct coordinates")
	}
	notified := false
	if err := client.Listen(dataID, func() { notified = true }); err != nil {
		t.Fatal(err)
	}
	sdk.listenParam.OnChange("namespace", client.group, dataID, "new content")
	if !notified || sdk.listenParam.DataId != dataID || sdk.listenParam.Group != client.group {
		t.Fatal("listener did not forward notification")
	}
	if err := client.CancelListen(dataID); err != nil || sdk.cancelParam.DataId != dataID || sdk.cancelParam.Group != client.group {
		t.Fatal("CancelListen did not pass coordinates")
	}
	client.Close()
	if !sdk.closed {
		t.Fatal("SDK client not closed")
	}
}

func TestInvalidAddressRejectedBeforeConnecting(t *testing.T) {
	for _, address := range []string{"", "nacos", ":8848", "nacos:0", "nacos:70000", "http://nacos:8848"} {
		if _, err := NewConfigClient(config.Nacos{ServerAddr: address}); err == nil {
			t.Fatalf("invalid address accepted: %s", address)
		}
	}
}
