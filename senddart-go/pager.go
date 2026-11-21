package senddart

import (
	"context"
	"errors"
	"fmt"
	"reflect"
)

// ErrStopPaging can be returned from a ForEach callback to stop early without
// an error: ForEach then returns nil.
var ErrStopPaging = errors.New("senddart: stop paging")

// ForEach walks every item of a cursor-paginated list, fetching page after
// page until HasMore is false, and calls fn once per item in order.
//
// list is any ...WithContext list method that takes *ListParams, passed as a
// method value — e.g. client.Campaigns.ListWithContext or
// client.Domains.ListWithContext. params sets the page size (Limit) and an
// optional starting After cursor; it is copied, never modified. Before is
// ignored: ForEach always pages forward by feeding the last item's Id back as
// After.
//
// Return ErrStopPaging from fn to stop early; any other error stops and is
// returned as-is. A list error is returned unchanged (a *SendDartError for
// API errors).
//
//	err := senddart.ForEach(ctx, &senddart.ListParams{Limit: 100},
//		client.Campaigns.ListWithContext,
//		func(c senddart.CampaignListItem) error {
//			fmt.Println(c.Id, c.Status)
//			return nil
//		})
//
// The item type must have an exported string field named Id, as every list
// row of this package does.
func ForEach[T any](ctx context.Context, params *ListParams, list func(context.Context, *ListParams) (*ListResponse[T], error), fn func(T) error) error {
	if ctx == nil {
		ctx = context.Background()
	}
	p := ListParams{}
	if params != nil {
		p.Limit = params.Limit
		p.After = params.After
	}
	for {
		page, err := list(ctx, &p)
		if err != nil {
			return err
		}
		if page == nil {
			return nil
		}
		for _, item := range page.Data {
			if err := fn(item); err != nil {
				if errors.Is(err, ErrStopPaging) {
					return nil
				}
				return err
			}
		}
		if !page.HasMore || len(page.Data) == 0 {
			return nil
		}
		next, err := itemId(page.Data[len(page.Data)-1])
		if err != nil {
			return err
		}
		if next == "" || next == p.After {
			// No usable cursor: stop rather than loop on the same page.
			return nil
		}
		p.After = next
	}
}

// itemId reads the exported string field Id of a list row.
func itemId(item any) (string, error) {
	v := reflect.ValueOf(item)
	for v.Kind() == reflect.Pointer {
		if v.IsNil() {
			return "", nil
		}
		v = v.Elem()
	}
	if v.Kind() == reflect.Struct {
		if f := v.FieldByName("Id"); f.IsValid() && f.Kind() == reflect.String {
			return f.String(), nil
		}
	}
	return "", fmt.Errorf("senddart: ForEach needs list rows with a string Id field, got %T", item)
}
